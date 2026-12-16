package com.fangke.visitor.app.auth.web;

import com.fangke.visitor.app.auth.service.AppAuthService;
import com.fangke.visitor.common.ApiResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 小程序一键登录响应（2026-12-16）：必须带上审批人身份字段。
 *
 * <p>之前 wx-login 只回了 token/role/subjectId/name/openid/bound/mock/expiresInSeconds，
 * 漏了 roleCodes/approver/bindingId —— 小程序静默重新登录后本地就丢了「审批人」身份。
 */
class AppAuthControllerTest {

    @Test
    @DisplayName("wx-login 响应带 approver / roleCodes / bindingId")
    void wxLoginReturnsApproverFields() {
        AppAuthService service = mock(AppAuthService.class);
        when(service.wxLogin("code-1")).thenReturn(new AppAuthService.WxLoginResult(
                "jwt-token", "APP_EMPLOYEE", 131L, "王世君", "ov9kH7rFj5VVHL0BlL1xMUVUZxGU",
                true, 28800, false, List.of(), true, 15L));
        AppAuthController controller = new AppAuthController(service);

        ApiResponse<Map<String, Object>> resp =
                controller.wxLogin(new AppAuthController.WxLoginRequest("code-1"));

        Map<String, Object> data = resp.getData();
        assertEquals(Boolean.TRUE, data.get("approver"));
        assertEquals(List.of(), data.get("roleCodes"));
        assertEquals(15L, data.get("bindingId"));
        assertEquals("ov9kH7rFj5VVHL0BlL1xMUVUZxGU", data.get("openid"));
        assertEquals(131L, data.get("subjectId"));
    }
}
