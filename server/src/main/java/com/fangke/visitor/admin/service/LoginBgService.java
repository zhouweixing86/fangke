package com.fangke.visitor.admin.service;

import com.fangke.visitor.admin.repository.AdminConfigRepository;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 登录页背景图（docs/03 C-119）。
 *
 * <p>为什么存对象存储而不是放进 `/opt/fangke/web`：前端每次发版会整目录覆盖，
 * 放在 web 里的图片会被冲掉；存 MinIO 后由 {@code GET /api/public/login-bg} 输出，
 * 发版不影响，也随每日备份一起留存。
 *
 * <p>配置项 {@code login.bg} 里存对象 key，空值表示使用默认渐变背景。
 */
@Service
public class LoginBgService {

    private static final Logger log = LoggerFactory.getLogger(LoginBgService.class);
    private static final String CONFIG_KEY = "login.bg";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 解码后上限 4MB：背景图没必要更大，也避免把内存打满。 */
    private static final int MAX_BYTES = 4 * 1024 * 1024;

    private final AdminConfigRepository configRepository;
    private final ConfigAdminService configService;
    private final StorageService storage;

    public LoginBgService(AdminConfigRepository configRepository, ConfigAdminService configService,
                          StorageService storage) {
        this.configRepository = configRepository;
        this.configService = configService;
        this.storage = storage;
    }

    /** 当前配置的对象 key（空表示用默认背景）。 */
    public Optional<String> currentKey() {
        return configRepository.find(CONFIG_KEY)
                .map(AdminConfigRepository.Row::configValue)
                .map(String::trim)
                .filter(v -> !v.isEmpty());
    }

    /** 管理端/登录页用来判断"有没有配背景图"以及做缓存击穿。 */
    public Map<String, Object> info() {
        Optional<String> key = currentKey();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("configured", key.isPresent());
        view.put("version", key.map(LoginBgService::versionOf).orElse(""));
        view.put("updatedAt", configRepository.find(CONFIG_KEY)
                .map(AdminConfigRepository.Row::updatedAt)
                .map(t -> t == null ? "" : t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .orElse(""));
        return view;
    }

    /** 上传/替换背景图（base64）。 */
    public void upload(String contentType, String base64, Long operatorId) {
        String type = normalizeType(contentType);
        if (!storage.configured()) {
            throw new BusinessException(ErrorCode.STORAGE_UNAVAILABLE, "对象存储未配置，无法保存背景图");
        }
        if (base64 == null || base64.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "图片内容为空");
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
        String ext = switch (type) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
        String key = "login/bg-" + LocalDateTime.now().format(STAMP) + ext;
        storage.putObject(key, bytes, type);
        configService.save(CONFIG_KEY, key, "登录页背景图", operatorId);
        log.info("登录页背景已更新 key={} size={}B 操作人={}", key, bytes.length, operatorId);
    }

    /** 恢复默认渐变背景。 */
    public void clear(Long operatorId) {
        configService.save(CONFIG_KEY, "", "登录页背景图", operatorId);
        log.info("登录页背景已恢复默认 操作人={}", operatorId);
    }

    /** 读图片字节；没配返回 null。 */
    public byte[] bytes() {
        return currentKey().map(key -> {
            try {
                return storage.getObject(key);
            } catch (RuntimeException e) {
                log.warn("读取登录页背景失败 key={}：{}", key, e.getMessage());
                return null;
            }
        }).orElse(null);
    }

    /** 根据 key 后缀判断 MIME。 */
    public String contentType() {
        return currentKey().map(key -> {
            String lower = key.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".png")) {
                return "image/png";
            }
            if (lower.endsWith(".webp")) {
                return "image/webp";
            }
            return "image/jpeg";
        }).orElse("image/jpeg");
    }

    private static String normalizeType(String contentType) {
        String type = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "image/jpeg", "image/jpg", "image/pjpeg" -> "image/jpeg";
            case "image/png" -> "image/png";
            case "image/webp" -> "image/webp";
            default -> throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "只支持 JPG / PNG / WebP 图片，当前：" + contentType);
        };
    }

    /** 版本号取 key 里的时间戳部分，用作前端缓存击穿参数。 */
    private static String versionOf(String key) {
        int dash = key.lastIndexOf("bg-");
        int dot = key.lastIndexOf('.');
        if (dash >= 0 && dot > dash) {
            return key.substring(dash + 3, dot);
        }
        return key;
    }
}
