package com.fangke.visitor.appointment.web;

import com.fangke.visitor.appointment.dto.AppointmentView;
import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.appointment.repository.AppointmentRepository;
import com.fangke.visitor.appointment.service.AppointmentService;
import com.fangke.visitor.appointment.service.VisitorService;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.common.PageResult;
import com.fangke.visitor.employee.repository.EmployeeRepository;
import com.fangke.visitor.employee.service.DeptService;
import com.fangke.visitor.security.AppAuthInterceptor;
import com.fangke.visitor.security.CryptoService;
import com.fangke.visitor.wxbind.repository.WxBindingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 「我的预约」归属（2026-12-16）：以 token 里的 openid 为准，不再全信 uid；
 * 同时把「自己微信提交的单」算进列表 / 详情归属。
 */
class AppVisitorControllerOwnershipTest {

    private AppointmentService appointmentService;
    private VisitorService visitorService;
    private AppointmentRepository appointmentRepository;
    private AppVisitorController controller;

    @BeforeEach
    void setUp() {
        appointmentService = mock(AppointmentService.class);
        visitorService = mock(VisitorService.class);
        appointmentRepository = mock(AppointmentRepository.class);
        controller = new AppVisitorController(appointmentService, visitorService, appointmentRepository,
                mock(EmployeeRepository.class), mock(DeptService.class), mock(CryptoService.class),
                mock(WxBindingRepository.class));
    }

    private MockHttpServletRequest visitorRequest(long uid, String openid) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/app/appointment");
        request.setAttribute(AppAuthInterceptor.ATTR_ROLE, "APP_VISITOR");
        request.setAttribute(AppAuthInterceptor.ATTR_SUBJECT_ID, uid);
        request.setAttribute(AppAuthInterceptor.ATTR_ROLES, List.of("APP_VISITOR"));
        if (openid != null) {
            request.setAttribute(AppAuthInterceptor.ATTR_OPENID, openid);
        }
        return request;
    }

    @Test
    @DisplayName("访客 token 带 openid：档案以 openid 为准，旧 uid 指向别人档案时不采信")
    void visitorIdentityResolvedByOpenid() {
        when(visitorService.findIdByOpenid("wx-other")).thenReturn(null);
        when(appointmentService.listByVisitor(isNull(), eq("wx-other"), any(), eq(1), eq(20)))
                .thenReturn(PageResult.of(0, 1, 20, List.of()));

        controller.list(null, null, 1, 20, visitorRequest(24L, "wx-other"));

        verify(appointmentService).listByVisitor(isNull(), eq("wx-other"), any(), eq(1), eq(20));
    }

    @Test
    @DisplayName("访客 token 带 openid 且是档案主人：按 openid 找到档案，列出名下预约")
    void visitorOwnerResolvedByOpenid() {
        when(visitorService.findIdByOpenid("wx-owner")).thenReturn(24L);
        when(appointmentService.listByVisitor(eq(24L), eq("wx-owner"), any(), eq(1), eq(20)))
                .thenReturn(PageResult.of(3, 1, 20, List.of()));

        controller.list(null, null, 1, 20, visitorRequest(0L, "wx-owner"));

        verify(appointmentService).listByVisitor(eq(24L), eq("wx-owner"), any(), eq(1), eq(20));
    }

    @Test
    @DisplayName("没有 openid claim 的老 token：沿用 uid 兼容到过期")
    void legacyTokenFallsBackToUid() {
        when(appointmentService.listByVisitor(eq(24L), isNull(), any(), eq(1), eq(20)))
                .thenReturn(PageResult.of(3, 1, 20, List.of()));

        controller.list(null, null, 1, 20, visitorRequest(24L, null));

        verify(appointmentService).listByVisitor(eq(24L), isNull(), any(), eq(1), eq(20));
    }

    @Test
    @DisplayName("详情归属：这一单是当前微信提交的（appointment.wx_openid）就能看")
    void detailAllowedForSubmitterOpenid() {
        Appointment appointment = new Appointment();
        appointment.setAppointmentNo("A2026121600011");
        appointment.setVisitorId(84L);
        appointment.setWxOpenid("wx-B");
        when(appointmentRepository.findByNo("A2026121600011")).thenReturn(Optional.of(appointment));
        when(visitorService.findIdByOpenid("wx-B")).thenReturn(null);
        when(appointmentService.detail("A2026121600011")).thenReturn(mock(AppointmentView.class));

        controller.detail("A2026121600011", visitorRequest(0L, "wx-B"));

        verify(appointmentService).detail("A2026121600011");
    }

    @Test
    @DisplayName("详情归属：别人档案名下的单 + 不是我提交的 → 403")
    void detailDeniedForOtherVisitor() {
        Appointment appointment = new Appointment();
        appointment.setAppointmentNo("A2026120200001");
        appointment.setVisitorId(24L);
        appointment.setWxOpenid("wx-owner");
        when(appointmentRepository.findByNo("A2026120200001")).thenReturn(Optional.of(appointment));
        when(visitorService.findIdByOpenid("wx-other")).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> controller.detail("A2026120200001", visitorRequest(24L, "wx-other")));
        assertEquals(ErrorCode.FORBIDDEN.code(), e.getCode());
    }
}
