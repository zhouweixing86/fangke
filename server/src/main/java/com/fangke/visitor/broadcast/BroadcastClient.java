package com.fangke.visitor.broadcast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fangke.visitor.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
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
 * <p>这套广播系统不能直接"传一句话就播"：文字播报必须先生成「预设文本」（讯飞在线合成 mp3），
 * 再用实时任务把它推到终端。所以一次播报 = 登录 → 建文本 → 等合成 → 推任务（→ 删文本）。
 *
 * <p>实测接口（2026-12-01，系统版本 2.6.1127_base）：
 * <ul>
 *   <li>{@code POST /v1/login} 帐号口令走明文，回 {@code value.token}，后续请求放 {@code access_token} 头</li>
 *   <li>{@code POST /v1/tts?t=new} 回 {@code data.id}，合成完成后 {@code ready=true}</li>
 *   <li>{@code PATCH /v1/real_time_task} 推实时播报任务</li>
 *   <li>{@code DELETE /v1/tts/{id}} 删预设文本</li>
 * </ul>
 */
@Component
public class BroadcastClient {

    private static final Logger log = LoggerFactory.getLogger(BroadcastClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 音源类型：文字转语音（页面上传的就是这个值）。 */
    private static final String AUDIO_SOURCE_TTS = "1";
    private static final int TIMEOUT_SECONDS = 8;
    /** token 失效时重登一次。 */
    private static final int RETRY_ON_AUTH = 1;

    private final AppProperties.Broadcast config;
    private final HttpClient http;
    private volatile String token;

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

    /** 建一条预设文本，返回 tts id。 */
    public long createTts(String name, String contents) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tts_name", name);
        body.put("contents", contents);
        body.put("vcn", config.getVoice());
        body.put("volume", config.getVolume());
        body.put("speed", config.getSpeed());
        JsonNode root = exchange("POST", "/v1/tts?t=new", body, token());
        long id = root.path("data").path("id").asLong(0);
        if (id <= 0) {
            throw new BroadcastException("广播系统创建文本失败：" + root.path("message").asText("无 id"));
        }
        return id;
    }

    /** 轮询等合成完成（讯飞在线合成通常 1~3 秒）。 */
    public boolean waitReady(long ttsId, String name, long timeoutMs) {
        long deadline = System.currentTimeMillis() + Math.max(1000, timeoutMs);
        String keyword = URLEncoder.encode(name, StandardCharsets.UTF_8);
        while (System.currentTimeMillis() < deadline) {
            try {
                JsonNode root = exchange("GET", "/v1/tts?keyword=" + keyword + "&page=1&limit=10", null, token());
                for (JsonNode item : root.path("data")) {
                    if (item.path("id").asLong() == ttsId && item.path("ready").asBoolean(false)) {
                        return true;
                    }
                }
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (RuntimeException e) {
                log.debug("查询 TTS 合成状态失败 ttsId={} {}", ttsId, e.getMessage());
                sleepQuietly(400);
            }
        }
        return false;
    }

    /** 推实时播报任务。 */
    public void play(List<Long> ttsIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("device_ids", deviceIds());
        body.put("audio_source", AUDIO_SOURCE_TTS);
        body.put("volume", config.getVolume());
        body.put("interval_time", 0);
        body.put("pre_send_time", 0);
        body.put("tts_ids", ttsIds);
        body.put("loop", 2);
        body.put("play_order", 0);
        exchange("PATCH", "/v1/real_time_task", body, token());
    }

    /** 删预设文本；失败只记日志（不影响播报结果）。 */
    public void deleteTts(long ttsId) {
        try {
            exchange("DELETE", "/v1/tts/" + ttsId, Map.of(), token());
        } catch (RuntimeException e) {
            log.debug("删除预设文本失败 ttsId={} {}", ttsId, e.getMessage());
        }
    }

    /** 终端在线情况，用于管理端「语音播报」页展示。 */
    public List<Map<String, Object>> devices() {
        JsonNode root = exchange("GET", "/v1/device?keyword=&page=1&limit=50", null, token());
        List<Map<String, Object>> list = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.path("id").asLong());
            row.put("code", item.path("code").asText(""));
            row.put("clientIp", item.path("client_ip").asText(""));
            row.put("online", item.path("online").asBoolean(false));
            list.add(row);
        }
        return list;
    }

    public List<Long> deviceIds() {
        List<Long> ids = new ArrayList<>();
        for (String part : config.getDeviceIds().split(",")) {
            String text = part.trim();
            if (text.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(text));
            } catch (NumberFormatException e) {
                log.warn("广播终端配置不是数字，已忽略：{}", text);
            }
        }
        return ids;
    }

    /* ---------------- 内部 ---------------- */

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
            } else if ("DELETE".equals(method)) {
                builder.header("Content-Type", "application/json")
                        .method("DELETE", HttpRequest.BodyPublishers.ofString(
                                body == null ? "{}" : MAPPER.writeValueAsString(body), StandardCharsets.UTF_8));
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

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
