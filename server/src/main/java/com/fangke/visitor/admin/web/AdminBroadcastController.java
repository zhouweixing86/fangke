package com.fangke.visitor.admin.web;

import com.fangke.visitor.admin.service.ConfigAdminService;
import com.fangke.visitor.audit.AuditLog;
import com.fangke.visitor.broadcast.BroadcastException;
import com.fangke.visitor.broadcast.BroadcastLog;
import com.fangke.visitor.broadcast.BroadcastService;
import com.fangke.visitor.broadcast.BroadcastSettings;
import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.security.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 语音播报（docs/03 C-132）：状态、测试播报、播报记录、文案设置。
 *
 * <p>地址/帐号/口令/终端在服务器 .env（{@code BROADCAST_*}），管理端只改"开不开、播什么、多快播"。
 */
@RestController
@RequestMapping("/api/admin/broadcast")
public class AdminBroadcastController {

    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public record TestRequest(String text) {
    }

    public record SettingsRequest(Boolean enabled, Boolean personEnabled, Boolean vehicleEnabled,
                                  String templateIn, String templateOut, Integer cooldownSeconds) {
    }

    private final BroadcastService service;
    private final ConfigAdminService configService;

    public AdminBroadcastController(BroadcastService service, ConfigAdminService configService) {
        this.service = service;
        this.configService = configService;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status(HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        Map<String, Object> view = new LinkedHashMap<>(service.status());
        view.put("queued", service.queued());
        return ApiResponse.ok(view);
    }

    @GetMapping("/log")
    public ApiResponse<List<Map<String, Object>>> log(@RequestParam(required = false) String date,
                                                      @RequestParam(defaultValue = "100") int limit,
                                                      HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        return ApiResponse.ok(service.logs(parseDate(date), limit).stream().map(this::toView).toList());
    }

    @GetMapping("/stats")
    public ApiResponse<Map<Integer, Integer>> stats(@RequestParam(required = false) String date,
                                                    HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        return ApiResponse.ok(service.stats(parseDate(date)));
    }

    @PostMapping("/test")
    @AuditLog(module = "BROADCAST", action = "TEST")
    public ApiResponse<Map<String, Object>> test(@RequestBody TestRequest body, HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        try {
            BroadcastLog log = service.test(body == null ? null : body.text(), RoleGuard.currentUserId(request));
            return ApiResponse.ok(log == null ? Map.of() : toView(log));
        } catch (BroadcastException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, e.getMessage());
        }
    }

    @PutMapping("/settings")
    @AuditLog(module = "BROADCAST", action = "SAVE")
    public ApiResponse<Void> saveSettings(@RequestBody SettingsRequest body, HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        Long operatorId = RoleGuard.currentUserId(request);
        if (body == null) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "参数不能为空");
        }
        if (body.enabled() != null) {
            save(BroadcastSettings.KEY_ENABLED, body.enabled() ? "true" : "false", "语音播报总开关", operatorId);
        }
        if (body.personEnabled() != null) {
            save(BroadcastSettings.KEY_PERSON_ENABLED, body.personEnabled() ? "true" : "false",
                    "人员通行播报", operatorId);
        }
        if (body.vehicleEnabled() != null) {
            save(BroadcastSettings.KEY_VEHICLE_ENABLED, body.vehicleEnabled() ? "true" : "false",
                    "车辆通行播报", operatorId);
        }
        if (body.templateIn() != null) {
            save(BroadcastSettings.KEY_TEMPLATE_IN, body.templateIn(), "进场播报文案", operatorId);
        }
        if (body.templateOut() != null) {
            save(BroadcastSettings.KEY_TEMPLATE_OUT, body.templateOut(), "离场播报文案", operatorId);
        }
        if (body.cooldownSeconds() != null) {
            save(BroadcastSettings.KEY_COOLDOWN_SECONDS, String.valueOf(Math.max(0, body.cooldownSeconds())),
                    "同人同车防抖秒数", operatorId);
        }
        return ApiResponse.ok();
    }

    /* ---------------- 内部 ---------------- */

    private void save(String key, String value, String remark, Long operatorId) {
        configService.save(key, value, remark, operatorId);
    }

    private LocalDate parseDate(String date) {
        if (date == null || date.isBlank()) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(date.trim());
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "日期格式应为 yyyy-MM-dd");
        }
    }

    private Map<String, Object> toView(BroadcastLog log) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", log.id());
        view.put("bizType", log.bizType());
        view.put("bizText", BroadcastLog.bizText(log.bizType()));
        view.put("direction", log.direction());
        view.put("directionText", BroadcastLog.directionText(log.direction()));
        view.put("personName", log.personName() == null ? "" : log.personName());
        view.put("personNo", log.personNo() == null ? "" : log.personNo());
        view.put("plateNo", log.plateNo() == null ? "" : log.plateNo());
        view.put("text", log.announceText());
        view.put("status", log.status());
        view.put("statusText", BroadcastLog.statusText(log.status()));
        view.put("ttsId", log.ttsId());
        view.put("error", log.error() == null ? "" : log.error());
        view.put("costMs", log.costMs());
        view.put("createdAt", log.createdAt() == null ? "" : DATETIME.format(log.createdAt()));
        view.put("finishedAt", log.finishedAt() == null ? "" : DATETIME.format(log.finishedAt()));
        return view;
    }
}
