package com.fangke.visitor.admin.web;

import com.fangke.visitor.admin.service.ImageAssetService;
import com.fangke.visitor.audit.AuditLog;
import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.security.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端：可替换界面素材（logo / 安全须知背景 / 侧边栏背景）。仅 ADMIN 可操作。
 */
@RestController
@RequestMapping("/api/admin/asset")
public class AdminAssetController {

    private final ImageAssetService service;

    public AdminAssetController(ImageAssetService service) {
        this.service = service;
    }

    @GetMapping("/{slot}")
    public ApiResponse<Map<String, Object>> info(@PathVariable String slot, HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        return ApiResponse.ok(service.info(slot));
    }

    /** 上传/替换：body 为 { contentType, base64 }（前端读文件转 base64）。 */
    @PostMapping("/{slot}")
    @AuditLog(module = "CONFIG", action = "ASSET_UPLOAD")
    public ApiResponse<Map<String, Object>> upload(@PathVariable String slot,
                                                   @RequestBody UploadRequest body,
                                                   HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        service.upload(slot, body == null ? null : body.contentType(),
                body == null ? null : body.base64(), RoleGuard.currentUserId(request));
        return ApiResponse.ok(service.info(slot));
    }

    @DeleteMapping("/{slot}")
    @AuditLog(module = "CONFIG", action = "ASSET_RESET")
    public ApiResponse<Map<String, Object>> reset(@PathVariable String slot, HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        service.clear(slot, RoleGuard.currentUserId(request));
        return ApiResponse.ok(service.info(slot));
    }

    public record UploadRequest(String contentType, String base64) {
    }
}
