package com.fangke.visitor.admin.web;

import com.fangke.visitor.admin.service.LoginBgService;
import com.fangke.visitor.audit.AuditLog;
import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.security.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端：登录页背景图（docs/03 C-119）。仅 ADMIN 可操作。
 */
@RestController
@RequestMapping("/api/admin/login-bg")
public class AdminLoginBgController {

    private final LoginBgService service;

    public AdminLoginBgController(LoginBgService service) {
        this.service = service;
    }

    /** 当前状态：是否已配置、版本号（用于缓存击穿）、最后更新时间。 */
    @GetMapping
    public ApiResponse<Map<String, Object>> info(HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        return ApiResponse.ok(service.info());
    }

    /** 上传/替换背景图：body 为 { contentType, base64 }（前端读文件转 base64）。 */
    @PostMapping
    @AuditLog(module = "CONFIG", action = "LOGIN_BG_UPLOAD")
    public ApiResponse<Map<String, Object>> upload(@RequestBody UploadRequest body, HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        service.upload(body == null ? null : body.contentType(), body == null ? null : body.base64(),
                RoleGuard.currentUserId(request));
        return ApiResponse.ok(service.info());
    }

    /** 恢复默认渐变背景。 */
    @DeleteMapping
    @AuditLog(module = "CONFIG", action = "LOGIN_BG_RESET")
    public ApiResponse<Map<String, Object>> reset(HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        service.clear(RoleGuard.currentUserId(request));
        return ApiResponse.ok(service.info());
    }

    /** 上传请求体。 */
    public record UploadRequest(String contentType, String base64) {
    }
}
