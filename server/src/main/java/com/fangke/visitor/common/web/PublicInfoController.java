package com.fangke.visitor.common.web;

import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.common.SafetyRules;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 公共只读信息（无需登录）：小程序访客端与管理端共用同一份内容。
 *
 * <p>为什么不放在 {@code /api/app/**}：那里会被 {@code AppAuthInterceptor} 拦住；
 * {@code /api/public/**} 不在拦截器注册范围内，访客未登录也能看安全须知。
 */
@RestController
@RequestMapping("/api/public")
public class PublicInfoController {

    /** 安全作业「十个必须」。 */
    @GetMapping("/safety-rules")
    public ApiResponse<Map<String, Object>> safetyRules() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("title", SafetyRules.TITLE);
        view.put("version", SafetyRules.VERSION);
        view.put("updatedAt", SafetyRules.UPDATED_AT);
        view.put("items", SafetyRules.RULES);
        return ApiResponse.ok(view);
    }
}
