package com.fangke.visitor.notify.service;

import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.appointment.model.Visitor;
import com.fangke.visitor.appointment.repository.AppointmentRepository;
import com.fangke.visitor.appointment.repository.VisitorRepository;
import com.fangke.visitor.approval.model.ApprovalTask;
import com.fangke.visitor.notify.model.Notification;
import com.fangke.visitor.notify.model.NotifyTemplates;
import com.fangke.visitor.wxbind.repository.WxBindingRepository;
import com.fangke.visitor.wxbind.service.WxSubscribeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 审批通知收件人口径（2026-12-16）：审批任务是部门/角色维度的，
 * 要通知「小程序我的审批里看得到这条待办」的微信绑定人（部门绑定 + 角色绑定），
 * 站内消息按 wx_binding.id 投递、订阅消息按绑定 openid 发。
 */
class DbNotifyPortTest {

    private NotifyService notifyService;
    private AppointmentRepository appointmentRepository;
    private VisitorRepository visitorRepository;
    private WxSubscribeService wxSubscribeService;
    private WxBindingRepository bindingRepository;
    private DbNotifyPort port;
    private Appointment appointment;

    @BeforeEach
    void setUp() {
        notifyService = mock(NotifyService.class);
        appointmentRepository = mock(AppointmentRepository.class);
        visitorRepository = mock(VisitorRepository.class);
        wxSubscribeService = mock(WxSubscribeService.class);
        bindingRepository = mock(WxBindingRepository.class);
        port = new DbNotifyPort(notifyService, appointmentRepository, visitorRepository,
                wxSubscribeService, bindingRepository);

        appointment = new Appointment();
        appointment.setId(100L);
        appointment.setAppointmentNo("A2026121600005");
        appointment.setVisitorId(1L);
        appointment.setDeptId(5L);
        appointment.setDeptIds("5,7");
        appointment.setPurpose("业务洽谈");
        appointment.setStartTime(LocalDateTime.of(2026, 12, 17, 9, 0));
        appointment.setEndTime(LocalDateTime.of(2026, 12, 17, 17, 0));

        Visitor visitor = new Visitor();
        visitor.setId(1L);
        visitor.setName("张三");
        when(visitorRepository.findById(1L)).thenReturn(Optional.of(visitor));
    }

    private ApprovalTask roleTask(String role) {
        return ApprovalTask.roleTask(100L, 1, role, 3L, 17L, "部门领导审批");
    }

    @Test
    @DisplayName("部门节点新待办：通知绑定了申请单部门的微信（站内 + 订阅消息）")
    void todoNotifiesDeptBindings() {
        when(bindingRepository.findTaskRecipients(List.of(5L, 7L), "DEPT")).thenReturn(List.of(
                new WxBindingRepository.Recipient(15L, "openid-wang", 131L),
                new WxBindingRepository.Recipient(23L, "openid-jiang", null)));

        port.approvalTodo(roleTask("DEPT"), appointment);

        verify(bindingRepository).findTaskRecipients(List.of(5L, 7L), "DEPT");
        verify(notifyService).notifyWxBinding(eq(15L), eq(NotifyTemplates.APPROVAL_TODO),
                any(NotifyTemplates.Content.class), eq("APPOINTMENT"), eq("A2026121600005"), isNull());
        verify(notifyService).notifyWxBinding(eq(23L), eq(NotifyTemplates.APPROVAL_TODO),
                any(NotifyTemplates.Content.class), eq("APPOINTMENT"), eq("A2026121600005"), isNull());

        ArgumentCaptor<WxSubscribeService.VisitInfo> captor =
                ArgumentCaptor.forClass(WxSubscribeService.VisitInfo.class);
        verify(wxSubscribeService).sendTodo(eq("openid-wang"), captor.capture());
        verify(wxSubscribeService).sendTodo(eq("openid-jiang"), any(WxSubscribeService.VisitInfo.class));
        WxSubscribeService.VisitInfo info = captor.getValue();
        assertEquals("张三", info.name());
        assertEquals("A2026121600005", info.no());
        assertEquals("业务洽谈", info.purpose());
        assertEquals("2026-12-17 09:00", info.start());
        assertEquals("2026-12-17 17:00", info.end());
    }

    @Test
    @DisplayName("没有命中任何微信绑定人：只记日志，不发站内也不发订阅消息")
    void todoWithoutRecipientsDoesNothing() {
        when(bindingRepository.findTaskRecipients(any(), anyString())).thenReturn(List.of());

        port.approvalTodo(roleTask("DEPT"), appointment);

        verify(notifyService, never()).notifyWxBinding(any(), anyString(),
                any(NotifyTemplates.Content.class), anyString(), anyString(), any());
        verifyNoInteractions(wxSubscribeService);
    }

    @Test
    @DisplayName("指定后台账号的任务（管理端待办）：不推小程序")
    void adminUserTaskIsSkipped() {
        ApprovalTask task = ApprovalTask.adminUserTask(100L, 1, 7L, null, 3L, 17L, "指定人员审批");

        port.approvalTodo(task, appointment);

        verifyNoInteractions(bindingRepository);
        verifyNoInteractions(notifyService);
        verifyNoInteractions(wxSubscribeService);
    }

    @Test
    @DisplayName("催办：同样按部门/角色绑定人提醒（不再发 receiver_id=0 的垃圾通知）")
    void reminderNotifiesDeptBindings() {
        when(appointmentRepository.findById(100L)).thenReturn(Optional.of(appointment));
        when(bindingRepository.findTaskRecipients(List.of(5L, 7L), "DEPT")).thenReturn(List.of(
                new WxBindingRepository.Recipient(15L, "openid-wang", 131L)));

        port.reminder(roleTask("DEPT"), appointment);

        ArgumentCaptor<String> dedup = ArgumentCaptor.forClass(String.class);
        verify(notifyService).notifyWxBinding(eq(15L), eq(NotifyTemplates.APPROVAL_REMIND),
                any(NotifyTemplates.Content.class), eq("APPOINTMENT"), eq("A2026121600005"), dedup.capture());
        assertTrue(dedup.getValue() != null && !dedup.getValue().isBlank(), "同一分钟催办要去重");
        verify(wxSubscribeService).sendTodo(eq("openid-wang"), any(WxSubscribeService.VisitInfo.class));
    }

    @Test
    @DisplayName("通知类型常量：微信审批人是 4（站内消息收件箱）")
    void receiverTypeConstant() {
        assertEquals(4, Notification.RECEIVER_WXBIND);
    }
}
