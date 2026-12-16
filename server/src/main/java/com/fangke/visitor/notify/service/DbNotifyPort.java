package com.fangke.visitor.notify.service;

import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.appointment.model.Visitor;
import com.fangke.visitor.appointment.repository.AppointmentRepository;
import com.fangke.visitor.appointment.repository.VisitorRepository;
import com.fangke.visitor.approval.model.ApprovalTask;
import com.fangke.visitor.approval.service.NotifyPort;
import com.fangke.visitor.notify.model.NotifyTemplates;
import com.fangke.visitor.wxbind.repository.WxBindingRepository;
import com.fangke.visitor.wxbind.service.WxSubscribeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 审批通知实现：把 M5 的 {@link NotifyPort} 事件翻译成站内消息 + 短信 + 微信订阅消息。
 *
 * <p>收件人口径（2026-12-16 修正）：审批任务是「部门/角色」维度的，通知对象 = 小程序「我的审批」里
 * <b>看得到这条待办</b>的人（与 {@code JdbcApprovalTaskRepository.pendingWhere} 同口径）：
 * 绑定了申请单部门的微信（{@code wx_binding_dept}）+ 绑定了该任务角色的微信（{@code wx_binding_role}）。
 * 站内消息按 {@code wx_binding.id} 投递（{@code Notification.RECEIVER_WXBIND}），部门二维码绑定人
 * 不一定有员工档案也能收到；微信订阅消息按绑定的 openid 直接发。
 */
@Component
public class DbNotifyPort implements NotifyPort {

    private static final Logger log = LoggerFactory.getLogger(DbNotifyPort.class);
    private static final DateTimeFormatter RANGE = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final NotifyService notifyService;
    private final AppointmentRepository appointmentRepository;
    private final VisitorRepository visitorRepository;
    private final WxSubscribeService wxSubscribeService;
    private final WxBindingRepository bindingRepository;

    public DbNotifyPort(NotifyService notifyService,
                        AppointmentRepository appointmentRepository,
                        VisitorRepository visitorRepository,
                        WxSubscribeService wxSubscribeService,
                        WxBindingRepository bindingRepository) {
        this.notifyService = notifyService;
        this.appointmentRepository = appointmentRepository;
        this.visitorRepository = visitorRepository;
        this.wxSubscribeService = wxSubscribeService;
        this.bindingRepository = bindingRepository;
    }

    @Override
    public void approvalTodo(ApprovalTask task, Appointment appointment) {
        try {
            if (task == null || appointment == null) {
                return;
            }
            String visitorName = visitorName(appointment);
            NotifyTemplates.Content content = NotifyTemplates.approvalTodo(visitorName,
                    appointment.getAppointmentNo(), range(appointment), appointment.getPurpose());
            WxSubscribeService.VisitInfo info = visitInfo(appointment, visitorName);
            List<WxBindingRepository.Recipient> recipients = recipientsOf(task, appointment);
            if (recipients.isEmpty()) {
                log.info("新待办未命中任何微信绑定审批人 appointment={} 任务={} 角色={}",
                        appointment.getAppointmentNo(), task.nodeName(), task.assigneeRole());
                return;
            }
            for (WxBindingRepository.Recipient recipient : recipients) {
                notifyService.notifyWxBinding(recipient.bindingId(), NotifyTemplates.APPROVAL_TODO, content,
                        "APPOINTMENT", appointment.getAppointmentNo(), null);
                wxSubscribeService.sendTodo(recipient.openid(), info);
            }
            log.info("新待办已通知 appointment={} 任务={} 微信审批人 {} 人",
                    appointment.getAppointmentNo(), task.nodeName(), recipients.size());
        } catch (Exception e) {
            log.warn("待办通知失败 task={} appointment={}：{}",
                    task == null ? null : task.id(), appointment == null ? null : appointment.getId(),
                    e.getMessage());
        }
    }

    @Override
    public void approvalResult(Long appointmentId, boolean passed, String reason) {
        try {
            Appointment appointment = appointmentRepository.findById(appointmentId).orElse(null);
            if (appointment == null || appointment.getVisitorId() == null) {
                return;
            }
            String visitorName = visitorName(appointment);
            NotifyTemplates.Content content = passed
                    ? NotifyTemplates.approvalPassed(visitorName, range(appointment))
                    : NotifyTemplates.approvalRejected(visitorName, range(appointment), reason);
            notifyService.notifyVisitor(appointment.getVisitorId(),
                    passed ? NotifyTemplates.APPROVAL_PASSED : NotifyTemplates.APPROVAL_REJECTED,
                    content, "APPOINTMENT", appointment.getAppointmentNo(), null, true);
            wxSubscribeService.sendResult(appointment.getVisitorId(), visitInfo(appointment, visitorName),
                    passed, reason);
        } catch (Exception e) {
            log.warn("审批结果通知失败 appointment={}：{}", appointmentId, e.getMessage());
        }
    }

    @Override
    public void reminder(ApprovalTask task, Appointment appointment) {
        try {
            if (task == null || appointment == null) {
                return;
            }
            String visitorName = visitorName(appointment);
            NotifyTemplates.Content content = NotifyTemplates.approvalRemind(visitorName,
                    appointment.getAppointmentNo(), range(appointment));
            // 催办会重复发生：用分钟时间片做去重后缀，同一分钟只发一条
            String slice = String.valueOf(System.currentTimeMillis() / 60_000);
            WxSubscribeService.VisitInfo info = visitInfo(appointment, visitorName);
            List<WxBindingRepository.Recipient> recipients = recipientsOf(task, appointment);
            for (WxBindingRepository.Recipient recipient : recipients) {
                notifyService.notifyWxBinding(recipient.bindingId(), NotifyTemplates.APPROVAL_REMIND,
                        content, "APPOINTMENT", appointment.getAppointmentNo(), slice);
                wxSubscribeService.sendTodo(recipient.openid(), info);
            }
            if (!recipients.isEmpty()) {
                log.info("催办通知 appointment={} 任务={} 微信审批人 {} 人",
                        appointment.getAppointmentNo(), task.nodeName(), recipients.size());
            }
        } catch (Exception e) {
            log.warn("催办通知失败 task={}：{}", task == null ? null : task.id(), e.getMessage());
        }
    }

    /* ---------------- 内部 ---------------- */

    /** 能处理该任务的微信绑定人：指定员工任务按员工找绑定；部门/角色任务按「部门绑定 + 角色绑定」找。 */
    private List<WxBindingRepository.Recipient> recipientsOf(ApprovalTask task, Appointment appointment) {
        if (task.assigneeType() == ApprovalTask.TYPE_EMPLOYEE) {
            if (task.assigneeId() == null) {
                return List.of();
            }
            return bindingRepository.findRecipientByEmployeeId(task.assigneeId()).stream().toList();
        }
        if (task.assigneeType() == ApprovalTask.TYPE_ADMIN_USER) {
            // 指定后台账号（管理端待办）：没有微信绑定，走管理端待办列表，不推小程序
            return List.of();
        }
        return bindingRepository.findTaskRecipients(deptIdsOf(appointment), task.assigneeRole());
    }

    /** 申请单的审批部门集合（dept_ids 逗号分隔，历史单回落到 dept_id）。 */
    private List<Long> deptIdsOf(Appointment appointment) {
        List<Long> ids = new ArrayList<>();
        String raw = appointment.getDeptIds();
        if (raw != null && !raw.isBlank()) {
            for (String piece : raw.split(",")) {
                String text = piece.trim();
                if (text.isEmpty()) {
                    continue;
                }
                try {
                    ids.add(Long.valueOf(text));
                } catch (NumberFormatException ignored) {
                    // 脏数据跳过，不能拖垮整次通知
                }
            }
        }
        if (ids.isEmpty() && appointment.getDeptId() != null) {
            ids.add(appointment.getDeptId());
        }
        return ids;
    }

    private String visitorName(Appointment appointment) {
        if (appointment.getVisitorId() == null) {
            return null;
        }
        return visitorRepository.findById(appointment.getVisitorId())
                .map(Visitor::getName)
                .orElse(null);
    }

    private String range(Appointment appointment) {
        if (appointment.getStartTime() == null || appointment.getEndTime() == null) {
            return "";
        }
        return RANGE.format(appointment.getStartTime()) + "-"
                + RANGE.format(appointment.getEndTime()).substring(6);
    }

    /** 订阅消息用的结构化信息（起止时间分开给，模板要哪个由映射决定）。 */
    private WxSubscribeService.VisitInfo visitInfo(Appointment appointment, String visitorName) {
        DateTimeFormatter minute = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        return new WxSubscribeService.VisitInfo(
                visitorName,
                appointment.getAppointmentNo(),
                appointment.getPurpose(),
                appointment.getStartTime() == null ? "" : minute.format(appointment.getStartTime()),
                appointment.getEndTime() == null ? "" : minute.format(appointment.getEndTime()),
                range(appointment));
    }
}
