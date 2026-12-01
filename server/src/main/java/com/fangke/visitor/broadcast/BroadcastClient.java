package com.fangke.visitor.broadcast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fangke.visitor.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * IP 网络广播系统接口客户端（docs/03 C-132）。
 *
 * <p>播报只用一个接口：{@code POST /v1/speech}，把文本和终端编码丢过去，服务端自己合成并推给终端播一遍。
 * 早期用「建预设文本 + 实时任务」那套走过弯路：会残留音频、还可能被「全域广播」卷进循环播放。
 *
 * <p>实测接口（2026-12-01，系统版本 2.6.1127_base）：
 * <ul>
 *   <li>{@code POST /v1/login} 帐号口令走明文，回 {@code value.token}，后续请求放 {@code access_token} 头</li>
 *   <li>{@code POST /v1/speech} 入参 {vcn, volume, speed, reg, sync, prompt, queue, text, device_codes}，
 *       回 {@code data[].code=200 已提交播放}</li>
 *   <li>{@code GET /v1/device} 取终端列表（{@code code} 才是 /v1/speech 要的 device_codes）</li>
 * </ul>
 */
@Component
public class BroadcastClient {

    private static final Logger log = LoggerFactory.getLogger(BroadcastClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int TIMEOUT_SECONDS = 8;
    /** token 失效时重登一次。 */
    private static final int RETRY_ON_AUTH = 1;
    /** device_id → device_code 映射缓存时长。 */
    private static final long CODE_CACHE_MS = 10 * 60 * 1000L;

    private final AppProperties.Broadcast config;
    private final HttpClient http;
    private volatile String token;
    private volatile Map<Long, String> idToCode = Map.of();
    private volatile long idToCodeAt;

    public BroadcastClient(AppProperties props) {
        this.config = props.getBroadcast();
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public AppProperties.Broadcast config() {
        return config;
    }

    public boolean configured() {
        return config.configured();
    }

    /** 强制下次重新登录（改了帐号或排查鉴权时用）。 */
    public void invalidateToken() {
        token = null;
    }

    /** 拿 token（带缓存）；拿不到抛异常。 */
    public synchronized String token() {
        if (token != null && !token.isBlank()) {
            return token;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", config.getUsername());
        body.put("password", config.getPassword());
        JsonNode root = exchange("POST", "/v1/login", body, null);
        String value = root.path("value").path("token").asText("");
        if (value.isBlank()) {
            throw new BroadcastException("广播系统登录失败：" + root.path("message").asText("无 token"));
        }
        token = value;
        log.info("广播系统登录成功 user={}", config.getUsername());
        return value;
    }

    /**
     * 直接文字转语音播报：终端播一遍就结束，不产生预设文本、不循环。
     *
     * @throws BroadcastException 广播系统未受理或全部终端失败
     */
    public void speak(String text) {
        List<String> codes = deviceCodes();
        if (codes.isEmpty()) {
            throw new BroadcastException("没有可用的播报终端（检查 BROADCAST_DEVICE_IDS）");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("vcn", config.getVoice());
        body.put("speed", config.getSpeed());
        body.put("volume", config.getVolume());
        body.put("reg", 0);
        body.put("sync", false);
        body.put("prompt", false);
        body.put("queue", false);
        body.put("text", text);
        body.put("device_codes", codes);
        JsonNode root = exchange("POST", "/v1/speech", body, token());
        int ok = 0;
        String error = null;
        for (JsonNode item : root.path("data")) {
            if (item.path("code").asInt(0) == 200) {
                ok++;
            } else {
                error = item.path("device_code").asText("") + " " + item.path("message").asText("播报失败");
            }
        }
        if (ok == 0) {
            throw new BroadcastException(error == null ? "广播系统未受理播报" : "播报失败：" + error);
        }
        log.debug("播报已下发 text={} devices={}", text, codes);
    }

    /** 终端在线情况，用于管理端「语音播报」页展示。 */
    public List<Map<String, Object>> devices() {
        JsonNode root = exchange("GET", "/v1/device?keyword=&page=1&limit=50", null, token());
        List<Map<String, Object>> list = new ArrayList<>();
        Map<Long, String> mapping = new LinkedHashMap<>();
        for (JsonNode item : root.path("data")) {
            long id = item.path("id").asLong();
            String code = item.path("code").asText("");
            mapping.put(id, code);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("code", code);
            row.put("clientIp", item.path("client_ip").asText(""));
            row.put("online", item.path("online").asBoolean(false));
            list.add(row);
        }
        idToCode = mapping;
        idToCodeAt = System.currentTimeMillis();
        return list;
    }

    /** 播报终端编码：配置里可以写 device_id（数字，自动换成编码），也可以直接写编码（6D8A4F1B）。 */
    public List<String> deviceCodes() {
        List<String> codes = new ArrayList<>();
        for (String part : config.getDeviceIds().split(",")) {
            String item = part.trim();
            if (item.isEmpty()) {
                continue;
            }
            if (item.matches("\\d+")) {
                String code = resolveCode(Long.parseLong(item));
                if (code == null || code.isBlank()) {
                    log.warn("播报终端 id={} 在广播系统里查不到编码，已跳过", item);
                    continue;
                }
                codes.add(code);
            } else {
                codes.add(item);
            }
        }
        return codes;
    }

    /* ---------------- 内部 ---------------- */

    private String resolveCode(long id) {
        if (System.currentTimeMillis() - idToCodeAt > CODE_CACHE_MS || idToCode.isEmpty()) {
            try {
                devices();
            } catch (RuntimeException e) {
                log.debug("刷新广播终端列表失败：{}", e.getMessage());
            }
        }
        return idToCode.get(id);
    }

    private JsonNode exchange(String method, String path, Object body, String accessToken) {
        return exchange(method, path, body, accessToken, RETRY_ON_AUTH);
    }

    private JsonNode exchange(String method, String path, Object body, String accessToken, int retryOnAuth) {
        String url = stripTrailingSlash(config.getBaseUrl()) + path;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Request-Type", "X-Request-Type")
                    .header("X-User-Lang", "cn");
            if (accessToken != null && !accessToken.isBlank()) {
                builder.header("access_token", accessToken);
            }
            if ("GET".equals(method)) {
                builder.GET();
            } else {
                builder.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(
                                body == null ? "{}" : MAPPER.writeValueAsString(body), StandardCharsets.UTF_8));
            }
            HttpResponse<String> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode root = MAPPER.readTree(response.body() == null || response.body().isBlank()
                    ? "{}" : response.body());
            int code = root.path("code").asInt(0);
            if (code == 998 || code == 999) {
                if (accessToken != null && retryOnAuth > 0) {
                    invalidateToken();
                    return exchange(method, path, body, token(), retryOnAuth - 1);
                }
                throw new BroadcastException("广播系统鉴权失败：" + root.path("message").asText(String.valueOf(code)));
            }
            if (code != 200) {
                throw new BroadcastException("广播系统返回异常 code=" + code + " " + root.path("message").asText(""));
            }
            return root;
        } catch (BroadcastException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BroadcastException("广播系统请求被中断");
        } catch (Exception e) {
            throw new BroadcastException("广播系统请求失败：" + e.getMessage());
        }
    }

    private static String stripTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
