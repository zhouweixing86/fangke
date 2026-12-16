package com.fangke.visitor.approval.service;

import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.appointment.model.AppointmentMate;
import com.fangke.visitor.appointment.model.Visitor;
import com.fangke.visitor.appointment.repository.AppointmentRepository;
import com.fangke.visitor.appointment.repository.VisitorRepository;
import com.fangke.visitor.appointment.service.AppointmentGateService;
import com.fangke.visitor.appointment.service.ApprovalStarter;
import com.fangke.visitor.approval.model.ApprovalCc;
import com.fangke.visitor.approval.model.ApprovalConfig;
import com.fangke.visitor.approval.model.ApprovalNode;
import com.fangke.visitor.approval.model.ApprovalTask;
import com.fangke.visitor.approval.model.ApprovalTemplate;
import com.fangke.visitor.approval.model.FlowNode;
import com.fangke.visitor.approval.repository.AppointmentFlowRepository;
import com.fangke.visitor.approval.repository.ApprovalActionRepository;
import com.fangke.visitor.approval.repository.ApprovalConfigRepository;
import com.fangke.visitor.approval.repository.ApprovalTaskRepository;
import com.fangke.visitor.approval.repository.ApprovalTemplateRepository;
import com.fangke.visitor.admin.repository.AdminUserRepository;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.common.PageResult;
import com.fangke.visitor.device.remote.DeviceQrConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 审批流（M5）：1/2 级审批、驳回、转办、加签、催办、待办角标。
 *
 * <p>核心规则：
 * <ul>
 *   <li>一级审批人 = 被访人；匹配不到时用配置的默认审批人（BR-A-002）</li>
 *   <li>二级审批人在一级通过时指定，候选仅 1 人时自动选中（C-24）</li>
 *   <li>二级审批人与一级相同 → 系统自动跳过（status=4）</li>
 *   <li>驳回必须填意见；驳回或撤回都要让其余待办失效</li>
 *   <li>加签 = 同层级并行任务，全部通过才进入下一级</li>
 *   <li>催办：同一任务按配置间隔与次数上限限流（BR-N-007）</li>
 * </ul>
 */
@Service
public class ApprovalService implements ApprovalStarter, ReminderPort {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);
    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final int ACTION_PASS = 1;
    private static final int ACTION_REJECT = 2;
    private static final int ACTION_TRANSFER = 3;
    private static final int ACTION_COUNTERSIGN = 4;
    private static final int ACTION_REMIND = 5;
    private static final int ACTION_SKIP = 6;
    private static final int ACTION_CC = 7;

    /** 审批操作人类型：4 = 微信小程序审批人（C-76，按扫码绑定的角色审批）。 */
    public static final int OPERATOR_APP_USER = 4;

    public record TodoView(long taskId, int level, String nodeName, String appointmentNo, String visitorName,
                           String idCardMask, String purpose, String startTime, String endTime,
                           /** 审批科室：申请单所属部门名称（小程序直接显示它） */
                           String deptName) {
    }

    /** 「已审批」列表行（微信端）。 */
    public record DoneView(long taskId, int level, String nodeName, String appointmentNo, String visitorName,
                           String purpose, int action, String actionText, String comment, String actedAt) {
    }

    public record ActionView(int action, String actionText, String operatorId, int operatorType,
                             String comment, List<String> gates, String at) {
    }

    /** 审批页门点选择：可选门点 + 访客申请集合 + 当前批准集合（默认等于申请集合）。 */
    public record GateOption(Long id, String name) {
    }

    public record GateAssignment(int gateScope, List<GateOption> selectable,
                                 List<Long> appliedGateIds, List<Long> approvedGateIds) {
    }

    /** 随行人员（审批人需要知道这一单实际带了几个人、都是谁）。 */
    public record MateView(String name, String phoneMask) {
    }

    public record DetailView(long taskId, int level, String nodeName, int status, String statusText,
                             String appointmentNo, int appointmentStatus, String appointmentStatusText,
                             String visitorName, String idCardMask, String visitorType, String purpose,
                             String visitPhoneMask, String startTime, String endTime,
                             GateAssignment gates,
                             boolean canAct, List<ActionView> actions,
                             /** 随行人员：跟随申请人一次放行，不单独刷证（C-111） */
                             List<MateView> mates,
                             /** 本节点是否允许调整门点（模板节点配置） */
                             boolean allowEditGates,
                             /** 审批科室：申请单所属部门名称（小程序显示这个） */
                             String deptName) {
    }

    public record PassResult(String appointmentNo, int status, String statusText,
                             boolean needSecondLevel, boolean dispatchStarted) {
    }

    private final ApprovalConfigRepository configRepository;
    private final ApprovalTemplateRepository templateRepository;
    private final ApprovalTaskRepository taskRepository;
    private final ApprovalActionRepository actionRepository;
    private final AppointmentRepository appointmentRepository;
    private final VisitorRepository visitorRepository;
    private final AdminUserRepository adminUserRepository;
    private final NotifyPort notifyPort;
    private final CcPort ccPort;
    private final DispatchTrigger dispatchTrigger;
    private final AppointmentGateService appointmentGateService;
    private final DeviceQrConfigService qrConfigService;
    private final AppointmentFlowRepository flowRepository;
    private final com.fangke.visitor.employee.repository.DeptRepository deptRepository;

    public ApprovalService(ApprovalConfigRepository configRepository,
                           ApprovalTemplateRepository templateRepository,
                           ApprovalTaskRepository taskRepository,
                           ApprovalActionRepository actionRepository,
                           AppointmentRepository appointmentRepository,
                           VisitorRepository visitorRepository,
                           AdminUserRepository adminUserRepository,
                           NotifyPort notifyPort,
                           CcPort ccPort,
                           DispatchTrigger dispatchTrigger,
                           AppointmentGateService appointmentGateService,
                           DeviceQrConfigService qrConfigService,
                           AppointmentFlowRepository flowRepository,
                           /** 审批科室展示用：申请单所属部门的名称 */
                           com.fangke.visitor.employee.repository.DeptRepository deptRepository) {
        this.deptRepository = deptRepository;
        this.configRepository = configRepository;
        this.templateRepository = templateRepository;
        this.taskRepository = taskRepository;
        this.actionRepository = actionRepository;
        this.appointmentRepository = appointmentRepository;
        this.visitorRepository = visitorRepository;
        this.adminUserRepository = adminUserRepository;
        this.notifyPort = notifyPort;
        this.ccPort = ccPort;
        this.dispatchTrigger = dispatchTrigger;
        this.appointmentGateService = appointmentGateService;
        this.qrConfigService = qrConfigService;
        this.flowRepository = flowRepository;
    }

    /* ---------------- 启动 / 取消 ---------------- */

    /**
     * 创建审批任务：按**启用的全局模板**建第 1 个节点的任务，并把整条流程**快照**下来（C-82）。
     *
     * <p>快照后管理员再改模板，在途单仍按提交时的层级/角色走完；新模板只影响之后新提交的预约。
     * 没有模板（或模板没配节点）时退回单级角色审批（用 {@code approval_config.l2_role}），
     * 保证升级后即使没配流程也能正常走。
     */
    @Override
    @Transactional
    public void start(Appointment appointment) {
        // 整改第 2 项：先取申请单所属部门的模板，没有则回退全单位 GLOBAL 模板
        ApprovalTemplate template = templateRepository.findEnabledForDept(appointment.getDeptId()).orElse(null);
        if (template == null && hasDisabledGlobalTemplate()) {
            // C-129：审批被停用 = 免审批，提交即通过（并直接下发门点授权、推送审批结果通知）
            finalizeApprove(appointment, false);
            log.info("审批已停用，预约免审自动通过 appointment={}，已触发授权下发",
                    appointment.getAppointmentNo());
            return;
        }
        List<FlowNode> chain = buildFlowChain(template);
        flowRepository.saveAll(appointment.getId(), chain);

        FlowNode first = chain.get(0);
        Long templateId = template == null ? null : template.id();
        long firstTaskId = createNodeTask(appointment, templateId, first);
        appointment.setStatus(first.seq() <= 1 ? Appointment.PENDING_L1 : Appointment.PENDING_L2);
        appointment.setCurrentTaskId(firstTaskId);
        appointmentRepository.update(appointment);

        if (template != null) {
            // 提交时抄送（只通知、不阻断）
            for (ApprovalCc cc : template.submitCcs()) {
                dispatchCc(cc.targetValue(), appointment, "提交时");
            }
        }
        notifyTodo(firstTaskId, appointment);
        log.info("创建审批任务 appointment={} 模板={} 节点1={} 已快照{}层",
                appointment.getAppointmentNo(), templateId, first.nodeName(), chain.size());
    }

    /**
     * 是否存在**被停用**的全局审批模板。
     *
     * <p>口径（C-129）：管理员把模板从「启用」切到「停用」= 免审批，新预约直接通过；
     * 而库里根本没有模板（新装、未配置）仍按兜底单级审批走，避免刚上线就无人把关。
     */
    private boolean hasDisabledGlobalTemplate() {
        return templateRepository.list().stream()
                .anyMatch(t -> ApprovalTemplate.SCOPE_GLOBAL.equalsIgnoreCase(t.scope()) && !t.enabled());
    }

    /** 把模板固化成流程链；没有模板时用单级兜底节点。 */
    private List<FlowNode> buildFlowChain(ApprovalTemplate template) {
        if (template == null || template.firstNode() == null) {
            ApprovalConfig config = configRepository.loadGlobal();
            log.warn("未配置审批模板，退回单级审批 role={}", config.roleOrDefault());
            return List.of(new FlowNode(1, "管理端审核", config.roleOrDefault(), true, List.of()));
        }
        List<FlowNode> chain = new ArrayList<>();
        int seq = 1;
        for (ApprovalNode node : template.orderedNodes()) {
            List<String> ccRoles = template.ccsOfNode(node.id()).stream()
                    .map(ApprovalCc::targetValue).distinct().toList();
            chain.add(new FlowNode(seq++, node.nodeName(), node.assigneeRole(),
                    node.allowEditGates(), ccRoles, node.assigneeType(),
                    FlowNode.joinIds(node.userIds())));
        }
        return chain;
    }

    /**
     * 按快照节点建任务（C-79：产品上只保留「或签」）。
     *
     * <p>一个节点只建**一条角色任务**：该角色任意一人（后台账号或微信审批人）通过即办结，
     * 因此单签/会签的区分已下沉为「用专属角色实现个签」。
     */
    private long createNodeTask(Appointment appointment, Long templateId, FlowNode node) {
        if (node.deptNode()) {
            // 部门领导节点：不绑定具体人，靠「申请单所属部门」可见（该部门二维码绑定人处理）
            return taskRepository.insert(ApprovalTask.roleTask(appointment.getId(), node.seq(),
                    ApprovalNode.DEPT_ROLE, templateId, null, node.nodeName()));
        }
        if (node.personNode()) {
            // 整改第 5 项：指定人员节点 → 每人一条账号任务，任一人通过即办结
            return createPersonTasks(appointment, templateId, null, node.seq(), node.nodeName(),
                    node.assigneeUserIds());
        }
        return taskRepository.insert(ApprovalTask.roleTask(appointment.getId(), node.seq(),
                node.assigneeRole(), templateId, null, node.nodeName()));
    }

    /** 指定人员节点建任务；返回第一条任务 id（当前待办指针）。 */
    private long createPersonTasks(Appointment appointment, Long templateId, Long nodeId, int seq,
                                   String nodeName, List<Long> userIds) {
        long first = 0L;
        for (Long userId : userIds) {
            long id = taskRepository.insert(ApprovalTask.adminUserTask(appointment.getId(), seq,
                    userId, null, templateId, nodeId, nodeName));
            if (first == 0L) {
                first = id;
            }
        }
        return first;
    }

    /** 历史在途单（V31 之前提交、没有快照）继续按模板建后续任务。 */
    private long createTemplateNodeTask(Appointment appointment, ApprovalTemplate template, ApprovalNode node) {
        if (node.deptNode()) {
            return taskRepository.insert(ApprovalTask.roleTask(appointment.getId(), node.seq(),
                    ApprovalNode.DEPT_ROLE, template.id(), node.id(), node.nodeName()));
        }
        if (node.personNode()) {
            return createPersonTasks(appointment, template.id(), node.id(), node.seq(),
                    node.nodeName(), node.userIds() == null ? List.of() : node.userIds());
        }
        return taskRepository.insert(ApprovalTask.roleTask(appointment.getId(), node.seq(),
                node.assigneeRole(), template.id(), node.id(), node.nodeName()));
    }

    @Override
    @Transactional
    public void cancel(Appointment appointment) {
        taskRepository.invalidatePending(appointment.getId());
        log.info("预约撤回，已失效待办 appointment={}", appointment.getAppointmentNo());
    }

    /* ---------------- 审批动作 ---------------- */

    /**
     * 管理端审核通过（操作人是后台账号 sys_user，不是员工）。
     *
     * <p>本节点办结后：会签未齐 → 等待；有下一节点 → 建下一节点任务；最后一节点 → 终审下发。
     */
    @Transactional
    public PassResult guardPass(Long taskId, Long operatorUserId, List<String> roles, String comment,
                                List<Long> approvedGateIds) {
        return doPass(taskId, operatorUserId, ApprovalTask.TYPE_ROLE, null, roles, comment,
                approvedGateIds);
    }

    /** 微信小程序审批通过（C-76）：身份来自扫码绑定的角色，审批轨迹记姓名。 */
    @Transactional
    public PassResult appPass(Long taskId, Long bindingId, String operatorName, List<String> roleCodes,
                              String comment, List<Long> approvedGateIds) {
        return appPass(taskId, bindingId, operatorName, roleCodes, List.of(), comment, approvedGateIds);
    }

    /** 同上，额外带上该微信绑定的部门集合（部门二维码口径）。 */
    @Transactional
    public PassResult appPass(Long taskId, Long bindingId, String operatorName, List<String> roleCodes,
                              List<Long> deptIds, String comment, List<Long> approvedGateIds) {
        return doPass(taskId, bindingId, OPERATOR_APP_USER, operatorName, roleCodes, deptIds, comment,
                approvedGateIds);
    }

    private PassResult doPass(Long taskId, Long operatorId, int operatorType, String operatorName,
                              List<String> roles, String comment, List<Long> approvedGateIds) {
        return doPass(taskId, operatorId, operatorType, operatorName, roles, List.of(), comment,
                approvedGateIds);
    }

    private PassResult doPass(Long taskId, Long operatorId, int operatorType, String operatorName,
                              List<String> roles, List<Long> deptIds, String comment,
                              List<Long> approvedGateIds) {
        ApprovalTask task = requirePendingAdminTask(taskId,
                operatorType == OPERATOR_APP_USER ? null : operatorId, roles, deptIds);
        // 抢占式处理：双击/重放时第二次改不到行，直接拒绝，避免重复审批记录
        if (!taskRepository.claimPending(taskId, ApprovalTask.STATUS_PASSED)) {
            throw new BusinessException(ErrorCode.TASK_ALREADY_HANDLED, "该任务已处理");
        }
        Appointment appointment = loadAppointment(task.appointmentId());
        ApprovalNode node = nodeOf(task);
        FlowNode flowNode = flowNodeOf(task);

        // 节点可以限制"能否改门点"，越权传值直接忽略，避免被前端绕过
        // 有快照就按**提交时**的限制（改模板不影响在途单）；历史单回落到模板节点
        boolean allowEditGates = flowNode != null ? flowNode.allowEditGates()
                : node == null || node.allowEditGates();
        List<Long> effectiveGates = allowEditGates ? approvedGateIds : null;

        List<Long> approved = effectiveGates == null
                ? null : appointmentGateService.saveApproved(appointment, effectiveGates);
        actionRepository.insert(taskId, appointment.getId(), operatorId, operatorName, operatorType,
                ACTION_PASS, null, trim(comment), gateSnapshot(approved));

        List<ApprovalTask> pending = taskRepository.findPendingByAppointment(appointment.getId());
        boolean nodeDone = pending.stream().noneMatch(t -> sameNode(t, task));
        if (!nodeDone) {
            log.info("会签节点还有待处理 appointment={} node={} 剩余={}",
                    appointment.getAppointmentNo(), task.nodeName(), pending.size());
            return new PassResult(appointment.getAppointmentNo(), appointment.getStatus(),
                    Appointment.statusText(appointment.getStatus()), true, false);
        }

        // 节点办结后抄送：快照里的角色（改模板不影响），历史单回落到模板配置
        List<String> ccRoles = flowNode == null ? List.of() : flowNode.ccRoles();
        if (flowNode == null && node != null) {
            ApprovalTemplate templateForCc = templateOf(task);
            if (templateForCc != null) {
                ccRoles = templateForCc.ccsOfNode(node.id()).stream()
                        .map(ApprovalCc::targetValue).distinct().toList();
            }
        }
        for (String role : ccRoles) {
            dispatchCc(role, appointment, "节点『" + task.nodeName() + "』已通过");
        }

        // 下一节点：优先用提交时的快照；历史单（无快照）继续按当前模板
        FlowNode nextFlow = flowRepository.next(appointment.getId(), task.level()).orElse(null);
        if (nextFlow != null) {
            long nextTaskId = createNodeTask(appointment,
                    task.templateId(), nextFlow);
            appointment.setStatus(Appointment.PENDING_L2);
            appointment.setCurrentTaskId(nextTaskId);
            appointmentRepository.update(appointment);
            notifyTodo(nextTaskId, appointment);
            log.info("进入下一审批节点（快照） appointment={} 节点={}({})",
                    appointment.getAppointmentNo(), nextFlow.seq(), nextFlow.nodeName());
            return new PassResult(appointment.getAppointmentNo(), appointment.getStatus(),
                    Appointment.statusText(appointment.getStatus()), true, false);
        }
        if (!flowRepository.findByAppointment(appointment.getId()).isEmpty()) {
            // 有快照且没有下一节点 = 末级通过
            return finalizeApprove(appointment, false);
        }

        ApprovalTemplate template = templateOf(task);
        ApprovalNode next = template == null ? null : template.nodeAfter(task.level());
        if (next == null) {
            return finalizeApprove(appointment, false);
        }
        long nextTaskId = createTemplateNodeTask(appointment, template, next);
        appointment.setStatus(Appointment.PENDING_L2);
        appointment.setCurrentTaskId(nextTaskId);
        appointmentRepository.update(appointment);
        notifyTodo(nextTaskId, appointment);
        log.info("进入下一审批节点 appointment={} 节点={}({})",
                appointment.getAppointmentNo(), next.seq(), next.nodeName());
        return new PassResult(appointment.getAppointmentNo(), appointment.getStatus(),
                Appointment.statusText(appointment.getStatus()), true, false);
    }

    /** 驳回（任一节点）：整单驳回并记录原因，其余待办全部失效。 */
    @Transactional
    public void guardReject(Long taskId, Long operatorUserId, List<String> roles, String comment) {
        doReject(taskId, operatorUserId, ApprovalTask.TYPE_ROLE, null, roles, comment);
    }

    /** 微信小程序驳回（C-76）。 */
    @Transactional
    public void appReject(Long taskId, Long bindingId, String operatorName, List<String> roleCodes,
                          String comment) {
        appReject(taskId, bindingId, operatorName, roleCodes, List.of(), comment);
    }

    /** 同上，额外带上该微信绑定的部门集合（部门二维码口径）。 */
    @Transactional
    public void appReject(Long taskId, Long bindingId, String operatorName, List<String> roleCodes,
                          List<Long> deptIds, String comment) {
        doReject(taskId, bindingId, OPERATOR_APP_USER, operatorName, roleCodes, deptIds, comment);
    }

    private void doReject(Long taskId, Long operatorId, int operatorType, String operatorName,
                          List<String> roles, String comment) {
        doReject(taskId, operatorId, operatorType, operatorName, roles, List.of(), comment);
    }

    private void doReject(Long taskId, Long operatorId, int operatorType, String operatorName,
                          List<String> roles, List<Long> deptIds, String comment) {
        if (comment == null || comment.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "拒绝放行必须填写原因");
        }
        ApprovalTask task = requirePendingAdminTask(taskId,
                operatorType == OPERATOR_APP_USER ? null : operatorId, roles, deptIds);
        if (!taskRepository.claimPending(taskId, ApprovalTask.STATUS_REJECTED)) {
            throw new BusinessException(ErrorCode.TASK_ALREADY_HANDLED, "该任务已处理");
        }
        Appointment appointment = loadAppointment(task.appointmentId());

        actionRepository.insert(taskId, appointment.getId(), operatorId, operatorName, operatorType,
                ACTION_REJECT, null, comment.trim(), null);
        taskRepository.invalidatePending(appointment.getId());

        appointment.setStatus(Appointment.REJECTED);
        appointment.setRejectReason(comment.trim());
        appointment.setCurrentTaskId(null);
        appointmentRepository.update(appointment);

        notifyPort.approvalResult(appointment.getId(), false, comment.trim());
        log.info("审批驳回 appointment={} task={} node={} operator={}({}) 原因={}",
                appointment.getAppointmentNo(), taskId, task.nodeName(), operatorId, operatorType,
                comment.trim());
    }

    /** 催办：同一任务按配置间隔与次数上限限流。 */
    @Transactional
    public int remind(Long taskId, Long operatorId) {
        ApprovalTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "审批任务不存在：" + taskId));
        if (!task.pending()) {
            throw new BusinessException(ErrorCode.TASK_ALREADY_HANDLED, "该任务已处理，无需催办");
        }
        ApprovalConfig config = configRepository.loadGlobal();
        if (task.reminderCount() >= config.reminderMaxPerTask()) {
            throw new BusinessException(ErrorCode.STATUS_NOT_ALLOWED,
                    "该任务最多催办 " + config.reminderMaxPerTask() + " 次");
        }
        if (task.lastReminderAt() != null) {
            long minutes = Duration.between(task.lastReminderAt(), LocalDateTime.now()).toMinutes();
            if (minutes < config.reminderIntervalMin()) {
                throw new BusinessException(ErrorCode.STATUS_NOT_ALLOWED,
                        "催办过于频繁，请 " + (config.reminderIntervalMin() - minutes) + " 分钟后再试");
            }
        }
        taskRepository.markReminder(taskId);
        actionRepository.insert(taskId, task.appointmentId(), operatorId, ACTION_REMIND, null, null);
        appointmentRepository.findById(task.appointmentId())
                .ifPresent(appointment -> notifyPort.reminder(task, appointment));
        int remaining = config.reminderMaxPerTask() - task.reminderCount() - 1;
        log.info("催办 task={} operator={} 剩余次数={}", taskId, operatorId, remaining);
        return remaining;
    }

    /** 新建待办后通知能处理它的审批人（站内消息 + 微信订阅消息）；通知失败不能影响审批主流程。 */
    private void notifyTodo(Long taskId, Appointment appointment) {
        if (taskId == null || taskId <= 0L) {
            return;
        }
        try {
            taskRepository.findById(taskId).ifPresent(task -> notifyPort.approvalTodo(task, appointment));
        } catch (Exception e) {
            log.warn("待办通知失败 appointment={} task={}：{}",
                    appointment.getAppointmentNo(), taskId, e.getMessage());
        }
    }

    /** 按预约单催办：找到当前待处理任务后走同一套限流逻辑。 */
    @Override
    @Transactional
    public int remindByAppointment(Long appointmentId, Long operatorId) {
        ApprovalTask task = taskRepository.findPendingByAppointment(appointmentId).stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.STATUS_NOT_ALLOWED,
                        "该预约单当前没有待处理的审批任务"));
        return remind(task.id(), operatorId);
    }

    /* ---------------- 管理端审批（多级） ---------------- */

    public long guardTodoCount(List<String> roles, Long adminUserId) {
        return taskRepository.countPendingByRoles(roles, adminUserId);
    }

    public PageResult<TodoView> guardTodoList(List<String> roles, Long adminUserId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<ApprovalTaskRepository.TodoRow> rows = taskRepository.findTodoByRoles(roles, adminUserId,
                (safePage - 1) * safeSize, safeSize);
        List<TodoView> list = rows.stream()
                .map(r -> new TodoView(r.taskId(), r.level(), r.nodeName(), r.appointmentNo(), r.visitorName(),
                        r.idCardMask(), r.purpose(),
                        DATETIME.format(r.startTime()), DATETIME.format(r.endTime()), r.deptName()))
                .toList();
        return PageResult.of(taskRepository.countPendingByRoles(roles, adminUserId), safePage, safeSize, list);
    }

    public DetailView guardDetail(Long taskId, List<String> roles, Long adminUserId) {
        ApprovalTask task = requireExists(taskId);
        boolean canAct = task.pending() && canAct(task, roles, adminUserId);
        return buildDetail(task, canAct);
    }

    /* ---------------- 微信小程序审批（C-76）：身份来自扫码绑定的角色 ---------------- */

    public long appTodoCount(List<String> roleCodes) {
        return appTodoCount(roleCodes, List.of());
    }

    /** 部门二维码绑定后：待办 = 角色任务 + 本部门范围内的单（整改口径）。 */
    public long appTodoCount(List<String> roleCodes, List<Long> deptIds) {
        return taskRepository.countPendingByRolesAndDepts(roleCodes, null, deptIds);
    }

    public PageResult<TodoView> appTodoList(List<String> roleCodes, int page, int size) {
        return appTodoList(roleCodes, List.of(), page, size);
    }

    public PageResult<TodoView> appTodoList(List<String> roleCodes, List<Long> deptIds, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<ApprovalTaskRepository.TodoRow> rows = taskRepository.findTodoByRolesAndDepts(roleCodes, null,
                deptIds, (safePage - 1) * safeSize, safeSize);
        List<TodoView> list = rows.stream()
                .map(r -> new TodoView(r.taskId(), r.level(), r.nodeName(), r.appointmentNo(), r.visitorName(),
                        r.idCardMask(), r.purpose(), DATETIME.format(r.startTime()), DATETIME.format(r.endTime()),
                        r.deptName()))
                .toList();
        return PageResult.of(taskRepository.countPendingByRolesAndDepts(roleCodes, null, deptIds),
                safePage, safeSize, list);
    }

    public DetailView appDetail(Long taskId, List<String> roleCodes) {
        return appDetail(taskId, roleCodes, List.of());
    }

    public DetailView appDetail(Long taskId, List<String> roleCodes, List<Long> deptIds) {
        ApprovalTask task = requireExists(taskId);
        boolean canAct = task.pending() && (canAct(task, roleCodes, null)
                || deptIdAllows(task, deptIds));
        if (!canAct) {
            throw new BusinessException(ErrorCode.NOT_TASK_OWNER, "该任务不是你的审批任务");
        }
        return buildDetail(task, canAct);
    }

    /** 部门二维码绑定的人：只要该单属于他绑定的部门，就有权处理。 */
    private boolean deptIdAllows(ApprovalTask task, List<Long> deptIds) {
        return deptIds != null && !deptIds.isEmpty()
                && taskRepository.taskInDepts(task.id(), deptIds);
    }

    /** 我已处理过的（通过/驳回）任务；C-80 支持按结果与日期筛选。 */
    public PageResult<DoneView> appDoneList(long bindingId, Integer action, LocalDate from, LocalDate to,
                                            int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<DoneView> list = taskRepository.findDoneByOperator(bindingId, OPERATOR_APP_USER, action,
                        from, to, (safePage - 1) * safeSize, safeSize).stream()
                .map(r -> new DoneView(r.taskId(), r.level(), r.nodeName(), r.appointmentNo(),
                        r.visitorName(), r.purpose(), r.action(), actionText(r.action()),
                        r.comment(), DATETIME.format(r.actedAt())))
                .toList();
        return PageResult.of(taskRepository.countDoneByOperator(bindingId, OPERATOR_APP_USER, action, from, to),
                safePage, safeSize, list);
    }

    /** 履职统计：我批了多少、其中通过/驳回各多少。 */
    public ApprovalTaskRepository.DoneStats appDoneStats(long bindingId, LocalDate from, LocalDate to) {
        return taskRepository.doneStats(bindingId, OPERATOR_APP_USER, from, to);
    }

    private boolean canAct(ApprovalTask task, List<String> roles, Long adminUserId) {
        if (task.adminUserTask()) {
            return adminUserId != null && adminUserId.equals(task.assigneeId());
        }
        if (!task.roleTask()) {
            return false;
        }
        List<String> safeRoles = roles == null ? List.of() : roles;
        return safeRoles.contains("ADMIN") || safeRoles.contains(task.assigneeRole());
    }

    private DetailView buildDetail(ApprovalTask task, boolean canAct) {
        Appointment appointment = loadAppointment(task.appointmentId());
        Visitor visitor = visitorRepository.findById(appointment.getVisitorId()).orElse(null);

        List<ActionView> actions = actionRepository.listByAppointment(appointment.getId()).stream()
                .map(a -> new ActionView(a.action(), actionText(a.action()),
                        a.operatorName() != null && !a.operatorName().isBlank()
                                ? a.operatorName() : String.valueOf(a.operatorId()),
                        a.operatorType(), a.comment(),
                        gateNames(a.gateSnapshot()), DATETIME.format(a.createdAt())))
                .toList();

        List<GateOption> selectable = appointmentGateService.selectableGates().stream()
                .map(g -> new GateOption(g.id(), g.gateName()))
                .toList();
        GateAssignment gates = new GateAssignment(appointment.getGateScope(), selectable,
                appointmentGateService.appliedGateIds(appointment),
                appointmentGateService.approvedGateIds(appointment));
        ApprovalNode node = nodeOf(task);
        FlowNode flowNode = flowNodeOf(task);
        String nodeName = task.nodeName() == null || task.nodeName().isBlank()
                ? ("第 " + task.level() + " 级审核") : task.nodeName();
        boolean allowEditGates = flowNode != null ? flowNode.allowEditGates()
                : node == null || node.allowEditGates();
        List<MateView> mates = appointmentRepository.findMates(appointment.getId()).stream()
                .filter(m -> !m.main())
                .map(m -> new MateView(m.name(), m.phoneMask() == null ? "" : m.phoneMask()))
                .toList();
        return new DetailView(task.id(), task.level(), nodeName, task.status(), taskStatusText(task.status()),
                appointment.getAppointmentNo(), appointment.getStatus(),
                Appointment.statusText(appointment.getStatus()),
                visitor == null ? "" : visitor.getName(),
                visitor == null ? "" : visitor.getIdCardMask(),
                appointment.getVisitorType(), appointment.getPurpose(), appointment.getVisitPhoneMask(),
                DATETIME.format(appointment.getStartTime()), DATETIME.format(appointment.getEndTime()),
                gates, canAct, actions, mates, allowEditGates, deptNameOf(appointment));
    }

    /** 申请单所属部门名称；没配部门时返回空串（界面回退显示节点名）。 */
    private String deptNameOf(Appointment appointment) {
        if (appointment == null || appointment.getDeptId() == null || deptRepository == null) {
            return "";
        }
        return deptRepository.findById(appointment.getDeptId())
                .map(com.fangke.visitor.employee.repository.DeptRepository.Dept::name)
                .orElse("");
    }

    private ApprovalTask requireExists(Long taskId) {        return taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "审批任务不存在：" + taskId));
    }

    /** 把审批动作里存的门点快照还原成门点名，供审批轨迹展示。 */
    private List<String> gateNames(String snapshot) {
        if (snapshot == null || snapshot.isBlank()) {
            return List.of();
        }
        List<Long> ids = Arrays.stream(snapshot.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::parseLong)
                .toList();
        return appointmentGateService.namesOf(ids);
    }

    public List<TodoView> todoForAppointment(Long appointmentId) {
        return taskRepository.findPendingByAppointment(appointmentId).stream()
                .map(t -> new TodoView(t.id(), t.level(), t.nodeName() == null ? "" : t.nodeName(),
                        appointmentRepository.findById(t.appointmentId())
                                .map(Appointment::getAppointmentNo).orElse(""),
                        "", "", "", "", "", ""))
                .toList();
    }

    public ApprovalConfig getConfig() {
        return configRepository.loadGlobal();
    }

    @Transactional
    public ApprovalConfig updateConfig(ApprovalConfig config) {
        // 单级审批：审核角色必填，级数固定 1（传 2 会被强制拉回，避免又出现"等员工审批"的死单）
        ApprovalConfig normalized = new ApprovalConfig(config.id(), config.scope(), 1,
                config.defaultL1User(), config.l2CandidateIds(), config.roleOrDefault(),
                config.reminderIntervalMin(), config.reminderMaxPerTask());
        configRepository.saveGlobal(normalized);
        log.info("审批配置更新 level=1 审核角色={} 催办间隔={}分 上限={}次",
                normalized.roleOrDefault(), normalized.reminderIntervalMin(),
                normalized.reminderMaxPerTask());
        return configRepository.loadGlobal();
    }

    /* ---------------- 内部 ---------------- */

    private PassResult finalizeApprove(Appointment appointment, boolean needSecond) {
        // 终审：确保批准集合已落库（申请「全部门点」的在这里快照成当时的启用门点）
        appointmentGateService.saveApproved(appointment, null);
        appointment.setStatus(Appointment.APPROVED);
        appointment.setCurrentTaskId(null);
        appointmentRepository.update(appointment);
        dispatchTrigger.trigger(appointment);
        // 二维码对所有预约默认开通：审批通过时顺手把设备接到平台核验地址（第三方 qrCodePush）
        try {
            qrConfigService.requestParamSync();
        } catch (Exception e) {
            log.warn("二维码核验地址下发失败 appointment={}：{}", appointment.getAppointmentNo(), e.getMessage());
        }
        notifyPort.approvalResult(appointment.getId(), true, null);
        log.info("终审通过 appointment={}，已触发授权下发", appointment.getAppointmentNo());
        return new PassResult(appointment.getAppointmentNo(), appointment.getStatus(),
                Appointment.statusText(appointment.getStatus()), needSecond, true);
    }

    /** 门点集合快照：写进审批动作流水，用于对比“申请 vs 批准”。 */
    private String gateSnapshot(List<Long> gateIds) {
        if (gateIds == null || gateIds.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Long id : gateIds) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        return sb.toString();
    }

    /** 待处理的**后台审批任务**校验：角色任务按角色，会签任务按账号，部门范围按绑定部门。 */
    private ApprovalTask requirePendingAdminTask(Long taskId, Long operatorUserId, List<String> roles) {
        return requirePendingAdminTask(taskId, operatorUserId, roles, List.of());
    }

    private ApprovalTask requirePendingAdminTask(Long taskId, Long operatorUserId, List<String> roles,
                                                 List<Long> deptIds) {
        ApprovalTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "审批任务不存在：" + taskId));
        if (!task.pending()) {
            throw new BusinessException(ErrorCode.TASK_ALREADY_HANDLED, "该任务已处理");
        }
        if (!task.adminApprovalTask()) {
            throw new BusinessException(ErrorCode.NOT_TASK_OWNER, "该任务不是后台审批任务");
        }
        if (canAct(task, roles, operatorUserId) || deptIdAllows(task, deptIds)) {
            return task;
        }
        throw new BusinessException(ErrorCode.NOT_TASK_OWNER, "不是该任务的审批人");
    }

    /** 抄送分发：{@code DEPT:<id>} 走部门，其余按角色（兼容历史数据）。 */
    private void dispatchCc(String target, Appointment appointment, String stage) {
        if (target == null || target.isBlank()) {
            return;
        }
        String visitor = visitorNameOf(appointment);
        String timeRange = timeRangeOf(appointment);
        if (target.startsWith("DEPT:")) {
            ccPort.ccToDept(target.substring(5), appointment.getId(), appointment.getAppointmentNo(),
                    visitor, timeRange, stage);
            return;
        }
        ccPort.ccToRole(target, appointment.getId(), appointment.getAppointmentNo(),
                visitor, timeRange, stage);
    }

    /** 任务对应的模板节点（历史任务没有 node_id，返回 null 表示按默认口径放开）。 */
    private ApprovalNode nodeOf(ApprovalTask task) {
        return task.nodeId() == null ? null : templateRepository.findNode(task.nodeId()).orElse(null);
    }

    /** 任务对应的**提交时快照**节点（V31 之前的老单没有，返回 null）。 */
    private FlowNode flowNodeOf(ApprovalTask task) {
        return flowRepository.find(task.appointmentId(), task.level()).orElse(null);
    }

    /** 任务所属模板：优先按 task.template_id，历史任务回落到当前启用模板。 */
    private ApprovalTemplate templateOf(ApprovalTask task) {
        if (task.templateId() != null) {
            ApprovalTemplate byId = templateRepository.findById(task.templateId()).orElse(null);
            if (byId != null) {
                return byId;
            }
        }
        return templateRepository.findEnabledGlobal().orElse(null);
    }

    /** 是否同一节点：优先比 node_id，历史任务按 level 比。 */
    private boolean sameNode(ApprovalTask a, ApprovalTask b) {
        if (a.nodeId() != null || b.nodeId() != null) {
            return a.nodeId() != null && a.nodeId().equals(b.nodeId());
        }
        return a.level() == b.level();
    }

    private String visitorNameOf(Appointment appointment) {
        return visitorRepository.findById(appointment.getVisitorId())
                .map(Visitor::getName).orElse("访客");
    }

    private String timeRangeOf(Appointment appointment) {
        return DATETIME.format(appointment.getStartTime()) + " ~ " + DATETIME.format(appointment.getEndTime());
    }

    private Appointment loadAppointment(Long appointmentId) {
        return appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "预约单不存在：" + appointmentId));
    }

    private String actionText(int action) {
        return switch (action) {
            case ACTION_PASS -> "通过";
            case ACTION_REJECT -> "驳回";
            case ACTION_TRANSFER -> "转办";
            case ACTION_COUNTERSIGN -> "加签";
            case ACTION_REMIND -> "催办";
            case ACTION_SKIP -> "系统跳过";
            case ACTION_CC -> "抄送";
            default -> "未知";
        };
    }

    private String taskStatusText(int status) {
        return switch (status) {
            case ApprovalTask.STATUS_PENDING -> "待处理";
            case ApprovalTask.STATUS_PASSED -> "已通过";
            case ApprovalTask.STATUS_REJECTED -> "已驳回";
            case ApprovalTask.STATUS_SKIPPED -> "已跳过";
            case ApprovalTask.STATUS_TRANSFERRED -> "已转办";
            case ApprovalTask.STATUS_INVALID -> "已失效";
            default -> "未知";
        };
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    /** 供详情页展示同行人（M6 会用，先留公共方法）。 */
    public List<AppointmentMate> mates(Long appointmentId) {
        return appointmentRepository.findMates(appointmentId);
    }
}
