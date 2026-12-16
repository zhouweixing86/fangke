package com.fangke.visitor.security;

import com.fangke.visitor.config.AppProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 小程序 App token：openid claim 透传到 request（2026-12-16）。
 *
 * <p>「我的预约」按 token 里的 openid 找自己提交的单 / 名下的访客档案，
 * 不再依赖「每次重新登录 + 档案 wx_openid 单槽位」。
 */
class AppAuthInterceptorOpenidTest {

    private JwtService jwtService() {
        AppProperties props = new AppProperties();
        props.getJwt().setSecret("unit-jwt-secret-0123456789abcdef");
        return new JwtService(props);
    }

    @Test
    @DisplayName("微信登录 token：带 openid claim，拦截器写入 request，审批人角色与绑定 ID 完整保留")
    void wxTokenCarriesOpenidClaim() {
        JwtService jwt = jwtService();
        String token = jwt.issue(24, "157****5025", List.of("APP_VISITOR", "APP_APPROVER"), 23L,
                "ov9kH7ugn5Gg4Ts5uTckPyOy7c3o");
        AppAuthInterceptor interceptor = new AppAuthInterceptor(jwt);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/app/appointment");
        request.setRequestURI("/api/app/appointment");
        request.addHeader("Authorization", "Bearer " + token);

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
        assertEquals("ov9kH7ugn5Gg4Ts5uTckPyOy7c3o", AppAuthInterceptor.openid(request));
        assertEquals(24L, AppAuthInterceptor.subjectId(request));
        assertEquals(23L, AppAuthInterceptor.bindId(request));
        assertTrue(AppAuthInterceptor.isVisitor(request));
        assertTrue(AppAuthInterceptor.isApprover(request));
    }

    @Test
    @DisplayName("老 token（没有 openid claim）不报错，openid 为 null")
    void legacyTokenWithoutOpenid() {
        JwtService jwt = mock(JwtService.class);
        Map<String, Object> claims = new HashMap<>();
        claims.put("uid", 0L);
        claims.put("sub", "微信用户");
        claims.put("roles", List.of("APP_VISITOR"));
        claims.put("bindId", 0L);
        claims.put("exp", Instant.now().getEpochSecond() + 3600);
        when(jwt.parse("old-token")).thenReturn(claims);
        AppAuthInterceptor interceptor = new AppAuthInterceptor(jwt);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/app/appointment");
        request.setRequestURI("/api/app/appointment");
        request.addHeader("Authorization", "Bearer old-token");

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
        assertNull(AppAuthInterceptor.openid(request));
        assertEquals(0L, AppAuthInterceptor.subjectId(request));
    }
}
