package com.fangke.visitor.broadcast;

import com.fangke.visitor.admin.repository.AdminConfigRepository;
import com.fangke.visitor.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 语音播报的运行期配置：地址/帐号/终端来自环境变量（口令不落库），
 * 开关与文案来自 sys_config，现场可以不重启就改。
 */
@Component
public class BroadcastSettings {

    /** 总开关（sys_config，缺省按环境变量启用结果）。 */
    public static final String KEY_ENABLED = "broadcast.enabled";
    /** 人员通行是否播报。 */
    public static final String KEY_PERSON_ENABLED = "broadcast.person-enabled";
    /** 车辆通行是否播报。 */
    public static final String KEY_VEHICLE_ENABLED = "broadcast.vehicle-enabled";
    /** 进场文案，{姓名} 为占位符。 */
    public static final String KEY_TEMPLATE_IN = "broadcast.template-in";
    /** 离场文案。 */
    public static final String KEY_TEMPLATE_OUT = "broadcast.template-out";
    /** 同一个人/车防抖秒数。 */
    public static final String KEY_COOLDOWN_SECONDS = "broadcast.cooldown-seconds";

    public static final String NAME_PLACEHOLDER = "{姓名}";

    private final AppProperties.Broadcast env;
    private final AdminConfigRepository configRepository;

    public BroadcastSettings(AppProperties props, AdminConfigRepository configRepository) {
        this.env = props.getBroadcast();
        this.configRepository = configRepository;
    }

    public AppProperties.Broadcast env() {
        return env;
    }

    /** 总开关：环境变量打开了、凭据齐了、且库里没被关掉。 */
    public boolean active() {
        return env.isEnabled() && env.configured() && bool(KEY_ENABLED, true);
    }

    /** 环境变量里是否配好了（用于管理端提示"没配置"）。 */
    public boolean configured() {
        return env.configured();
    }

    public boolean personEnabled() {
        return bool(KEY_PERSON_ENABLED, true);
    }

    public boolean vehicleEnabled() {
        return bool(KEY_VEHICLE_ENABLED, true);
    }

    public String templateIn() {
        return text(KEY_TEMPLATE_IN, env.getTemplateIn());
    }

    public String templateOut() {
        return text(KEY_TEMPLATE_OUT, env.getTemplateOut());
    }

    public int cooldownSeconds() {
        return number(KEY_COOLDOWN_SECONDS, env.getCooldownSeconds());
    }

    /** 按方向套文案，把 {姓名} 换成真实人名。 */
    public String render(boolean enter, String name) {
        String template = enter ? templateIn() : templateOut();
        String safe = name == null ? "" : name.trim();
        return template.replace(NAME_PLACEHOLDER, safe).trim();
    }

    /** 管理端展示用。 */
    public Map<String, Object> view() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("envEnabled", env.isEnabled());
        view.put("configured", env.configured());
        view.put("active", active());
        view.put("baseUrl", env.getBaseUrl() == null ? "" : env.getBaseUrl());
        view.put("username", env.getUsername() == null ? "" : env.getUsername());
        view.put("deviceIds", env.getDeviceIds() == null ? "" : env.getDeviceIds());
        view.put("volume", env.getVolume());
        view.put("voice", env.getVoice());
        view.put("speed", env.getSpeed());
        view.put("personEnabled", personEnabled());
        view.put("vehicleEnabled", vehicleEnabled());
        view.put("templateIn", templateIn());
        view.put("templateOut", templateOut());
        view.put("cooldownSeconds", cooldownSeconds());
        return view;
    }

    /* ---------------- 内部 ---------------- */

    private boolean bool(String key, boolean fallback) {
        Optional<String> value = value(key);
        if (value.isEmpty()) {
            return fallback;
        }
        String text = value.get().trim();
        return "1".equals(text) || "true".equalsIgnoreCase(text) || "yes".equalsIgnoreCase(text);
    }

    private int number(String key, int fallback) {
        Optional<String> value = value(key);
        if (value.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.get().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String text(String key, String fallback) {
        return value(key).map(String::trim).filter(s -> !s.isEmpty()).orElse(fallback == null ? "" : fallback);
    }

    private Optional<String> value(String key) {
        return configRepository.find(key).map(AdminConfigRepository.Row::configValue)
                .filter(v -> v != null && !v.isBlank());
    }
}
