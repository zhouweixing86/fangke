package com.fangke.visitor.common.web;

import com.fangke.visitor.admin.service.LoginBgService;
import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.safety.model.SafetyRule;
import com.fangke.visitor.safety.service.SafetyRuleService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 公共只读信息（无需登录）：小程序访客端与管理端共用同一份内容。
 *
 * <p>为什么不放在 {@code /api/app/**}：那里会被 {@code AppAuthInterceptor} 拦住；
 * {@code /api/public/**} 不在拦截器注册范围内，访客未登录也能看安全须知。
 */
@RestController
@RequestMapping("/api/public")
public class PublicInfoController {

    private final SafetyRuleService safetyRuleService;
    private final LoginBgService loginBgService;

    public PublicInfoController(SafetyRuleService safetyRuleService, LoginBgService loginBgService) {
        this.safetyRuleService = safetyRuleService;
        this.loginBgService = loginBgService;
    }

    /** 安全作业「十个必须」：内容由后台维护，小程序与管理端同源。 */
    @GetMapping("/safety-rules")
    public ApiResponse<Map<String, Object>> safetyRules() {
        List<SafetyRule> rules = safetyRuleService.list();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("title", safetyRuleService.title());
        view.put("footer", safetyRuleService.footer());
        view.put("version", "v1.0");
        view.put("updatedAt", safetyRuleService.updatedAt());
        view.put("items", rules);
        return ApiResponse.ok(view);
    }

    /**
     * 登录页背景图是否已配置（登录页据此决定要不要加载图片，避免拉一张 2MB 的图才发现没有）。
     */
    @GetMapping("/login-bg/info")
    public ApiResponse<Map<String, Object>> loginBgInfo() {
        return ApiResponse.ok(loginBgService.info());
    }

    /**
     * 输出登录页背景图字节。不配置时返回 204，前端保持默认渐变背景。
     *
     * <p>不走 MinIO 直链：桶是私有的，预签名 URL 几分钟就过期，登录页背景需要长期稳定。
     */
    @GetMapping("/login-bg")
    public ResponseEntity<byte[]> loginBg() {
        byte[] bytes = loginBgService.bytes();
        if (bytes == null || bytes.length == 0) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(loginBgService.contentType()))
                // 5 分钟内允许浏览器缓存，换图后最多 5 分钟生效
                .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic())
                .body(bytes);
    }
}
