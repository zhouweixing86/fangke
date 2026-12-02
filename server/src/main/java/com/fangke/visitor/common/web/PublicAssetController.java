package com.fangke.visitor.common.web;

import com.fangke.visitor.admin.service.ImageAssetService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.TimeUnit;

/**
 * 界面素材的公开读取端口（无需登录）：logo、安全须知背景、侧边栏背景。
 *
 * <p>不配时返回 204，前端保持默认样式。
 */
@RestController
@RequestMapping("/api/public/asset")
public class PublicAssetController {

    private final ImageAssetService service;

    public PublicAssetController(ImageAssetService service) {
        this.service = service;
    }

    @GetMapping("/{slot}")
    public ResponseEntity<byte[]> get(@PathVariable String slot) {
        byte[] bytes = service.bytes(slot);
        if (bytes == null || bytes.length == 0) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(service.contentType(slot)))
                .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic())
                .body(bytes);
    }
}
