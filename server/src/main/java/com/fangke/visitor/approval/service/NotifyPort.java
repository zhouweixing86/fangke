package com.fangke.visitor.approval.service;

import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.approval.model.ApprovalTask;

/**
 * 通知出口（订阅消息 / 待办角标 / 催办）。
 *
 * <p>2026-12-16：方法改为传 {@link ApprovalTask} / {@link Appointment}。
 * 之前只传 employeeId，而审批任务是「部门/角色」维度的（assignee_id=0），
 * 通知对象要按「谁看得到这条待办」来算（部门二维码绑定人 / 角色绑定人），
 * 传 employeeId 根本定位不到收件人。
 */
public interface NotifyPort {

    /** 有新待办：通知能处理该任务的小程序审批人（站内消息 + 微信订阅消息）。 */
    void approvalTodo(ApprovalTask task, Appointment appointment);

    /** 审批结果通知申请人。 */
    void approvalResult(Long appointmentId, boolean passed, String reason);

    /** 催办：提醒能处理该任务的审批人。 */
    void reminder(ApprovalTask task, Appointment appointment);

    static NotifyPort noop() {
        return new NotifyPort() {
            @Override
            public void approvalTodo(ApprovalTask task, Appointment appointment) {
            }

            @Override
            public void approvalResult(Long appointmentId, boolean passed, String reason) {
            }

            @Override
            public void reminder(ApprovalTask task, Appointment appointment) {
            }
        };
    }
}
