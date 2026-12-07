package com.fangke.visitor.approval.repository;

import com.fangke.visitor.approval.model.ApprovalTask;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ApprovalTaskRepository {

    /** 待办列表行（已 join 预约单与访客，避免前端再查）。 */
    record TodoRow(
            Long taskId,
            int level,
            String nodeName,
            Long appointmentId,
            String appointmentNo,
            String visitorName,
            String idCardMask,
            String purpose,
            LocalDateTime startTime,
            LocalDateTime endTime,
            LocalDateTime createdAt,
            /** 审批科室（申请单所属部门的名称），小程序直接显示这个而不是节点名。 */
            String deptName) {
    }

    long insert(ApprovalTask task);

    Optional<ApprovalTask> findById(Long id);

    List<ApprovalTask> findPendingByAppointment(Long appointmentId);

    Optional<ApprovalTask> findPendingByAppointmentAndLevel(Long appointmentId, int level);

    long countPending(Long assigneeId);

    /**
     * 后台待办数：**角色任务**（当前账号拥有的任一角色）+ **账号任务**（会签节点指派给本人）。
     *
     * @param adminUserId 当前后台账号 id；为 null 时只统计角色任务
     */
    long countPendingByRoles(List<String> roles, Long adminUserId);

    List<TodoRow> findTodo(Long assigneeId, int offset, int limit);

    /**
     * 后台待办列表：角色任务（该角色任一账号都能看到）+ 指派给本人的账号任务。
     */
    List<TodoRow> findTodoByRoles(List<String> roles, Long adminUserId, int offset, int limit);

    /**
     * 部门 + 角色的待办数（部门二维码绑定后）。
     *
     * <p>申请单提交时按「来访区域 → 主责部门」写入 {@code appointment.dept_id}，
     * 绑定了该部门二维码的人应当能看到这些单——无论节点配的是角色还是指定人员（L5 口径）。
     * 默认退回旧的纯角色口径，测试替身无需改动。
     */
    default long countPendingByRolesAndDepts(List<String> roles, Long adminUserId, List<Long> deptIds) {
        return countPendingByRoles(roles, adminUserId);
    }

    /** 部门 + 角色的待办列表；默认退回旧的纯角色口径。 */
    default List<TodoRow> findTodoByRolesAndDepts(List<String> roles, Long adminUserId, List<Long> deptIds,
                                                 int offset, int limit) {
        return findTodoByRoles(roles, adminUserId, offset, limit);
    }

    /** 该任务所属申请单的部门是否在给定部门集合内；默认 false。 */
    default boolean taskInDepts(Long taskId, List<Long> deptIds) {
        return false;
    }

    /**
     * 抢占一条待办：只有还是「待处理」时才能改成目标状态。
     *
     * <p>双击/重放提交时第二次会更新 0 行，调用方据此拒绝重复处理，
     * 从根上避免同一任务产生多条一模一样的审批记录。
     */
    default boolean claimPending(Long taskId, int status) {
        updateStatus(taskId, status);
        return true;
    }

    /** 「已审批」行（C-76）：微信审批人按 operator_id + operator_type 查自己处理过的任务。 */
    record DoneRow(long taskId, int level, String nodeName, long appointmentId, String appointmentNo,
                   String visitorName, String purpose, int action, String comment, LocalDateTime actedAt) {
    }

    /** 履职统计（C-80）：我批了多少、其中通过/驳回各多少。 */
    record DoneStats(long total, long approved, long rejected) {
    }

    List<DoneRow> findDoneByOperator(long operatorId, int operatorType, Integer action,
                                     LocalDate from, LocalDate to, int offset, int limit);

    long countDoneByOperator(long operatorId, int operatorType, Integer action,
                             LocalDate from, LocalDate to);

    DoneStats doneStats(long operatorId, int operatorType, LocalDate from, LocalDate to);

    void updateStatus(Long id, int status);

    void updateAssignee(Long id, Long assigneeId);

    void markReminder(Long id);

    /** 预约单撤回/驳回时，把其余待处理任务置为已失效。 */
    void invalidatePending(Long appointmentId);

    /**
     * 超时未处理的待办（created_at 早于 createdBefore，且从未催办或上次催办早于 lastRemindBefore）。
     * 定时催办任务用。
     */
    List<Long> findStalePending(LocalDateTime createdBefore, LocalDateTime lastRemindBefore, int limit);
}
