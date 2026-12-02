package com.fangke.visitor.admin.service;

import com.fangke.visitor.admin.repository.AdminConfigRepository;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 可替换图片素材（品牌 logo、安全须知背景、侧边栏背景）。
 *
 * <p>与登录页背景图同一套做法：图片存对象存储，配置里只存 key，前端通过
 * {@code GET /api/public/asset/{slot}} 取字节 —— 这样管理端发版覆盖 /opt/fangke/web 时不会把图冲掉。
 *
 * <p>槽位固定三个：{@code logo} / {@code safety-bg} / {@code nav-bg}。
 */
@Service
public class ImageAssetService {

    private static final Logger log = LoggerFactory.getLogger(ImageAssetService.class);
    /** 解码后上限 4MB。 */
    private static final int MAX_BYTES = 4 * 1024 * 1024;

    /** 槽位 → 配置键。 */
    private static final Map<String, String> SLOTS = Map.of(
            "logo", "ui.logo",
            "safety-bg", "safety.bg",
            "nav-bg", "ui.nav-bg");

    private final AdminConfigRepository configRepository;
    private final ConfigAdminService configService;
    private final StorageService storage;

    public ImageAssetService(AdminConfigRepository configRepository, ConfigAdminService configService,
                             StorageService storage) {
        this.configRepository = configRepository;
        this.configService = configService;
        this.storage = storage;
    }

    public static boolean validSlot(String slot) {
        return slot != null && SLOTS.containsKey(slot);
    }

    private String keyOf(String slot) {
        if (!validSlot(slot)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "不支持的图片槽位：" + slot);
        }
        return SLOTS.get(slot);
    }

    private Optional<String> objectKey(String slot) {
        return configRepository.find(keyOf(slot))
                .map(AdminConfigRepository.Row::configValue)
                .map(String::trim)
                .filter(v -> !v.isEmpty());
    }

    /** 是否已配置 + 版本号（用于缓存击穿）。 */
    public Map<String, Object> info(String slot) {
        Optional<String> key = objectKey(slot);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("slot", slot);
        view.put("configured", key.isPresent());
        view.put("version", key.map(ImageAssetService::versionOf).orElse(""));
        view.put("updatedAt", configRepository.find(keyOf(slot))
                .map(AdminConfigRepository.Row::updatedAt)
                .map(t -> t == null ? ""
                        : t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .orElse(""));
        return view;
    }

    /** 上传/替换（base64，前端读文件转）。 */
    public void upload(String slot, String contentType, String base64, Long operatorId) {
        String key = keyOf(slot);
        if (base64 == null || base64.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "请选择图片");
        }
        String raw = base64.contains(",") ? base64.substring(base64.indexOf(',') + 1) : base64;
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(raw);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "图片内容不是合法的 base64");
        }
        if (bytes.length == 0) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "图片内容为空");
        }
        if (bytes.length > MAX_BYTES) {
            throw new BusinessException(ErrorCode.PARAM_TOO_LONG, "图片不能超过 4MB");
        }
        String type = contentType == null || contentType.isBlank() ? "image/jpeg"
                : contentType.trim().toLowerCase(Locale.ROOT);
        if (!type.startsWith("image/")) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "只支持图片文件");
        }
        String objectKey = "ui/" + slot + "/" + System.currentTimeMillis() + extensionOf(type);
        storage.putObject(objectKey, bytes, type);
        configService.save(key, objectKey, "界面素材：" + slot + "（" + type + "）", operatorId);
        log.info("上传界面素材 slot={} key={} size={}KB operator={}", slot, objectKey,
                bytes.length / 1024, operatorId);
    }

    /** 恢复默认（删除配置项）。 */
    public void clear(String slot, Long operatorId) {
        configService.save(keyOf(slot), "", "界面素材：" + slot + "（已恢复默认）", operatorId);
        log.info("清除界面素材 slot={} operator={}", slot, operatorId);
    }

    /** 取图片字节；没配或读不到返回 null。 */
    public byte[] bytes(String slot) {
        Optional<String> key = objectKey(slot);
        if (key.isEmpty() || !storage.configured()) {
            return null;
        }
        try {
            return storage.getObject(key.get());
        } catch (Exception e) {
            log.warn("读取界面素材失败 slot={}：{}", slot, e.getMessage());
            return null;
        }
    }

    /** 图片 MIME：按对象 key 后缀推断。 */
    public String contentType(String slot) {
        String key = objectKey(slot).orElse("");
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        return "image/jpeg";
    }

    private static String extensionOf(String contentType) {
        return switch (contentType) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            case "image/gif" -> ".gif";
            default -> ".jpg";
        };
    }

    private static String versionOf(String objectKey) {
        int idx = objectKey.lastIndexOf('/');
        String name = idx >= 0 ? objectKey.substring(idx + 1) : objectKey;
        return name.replaceAll("[^0-9]", "");
    }
}
