package com.fangke.visitor.wxbind.service;

import com.fangke.visitor.appointment.repository.VisitorRepository;
import com.fangke.visitor.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信订阅消息（一次性订阅，docs/26 B1）。
 *
 * <p>为什么放在这里：站内消息只有打开小程序才看得到，审批人在微信里收到一条服务通知
 * 才知道有新的待办，访客也能第一时间知道审批结果。
 *
 * <p>约束：
 * <ul>
 *   <li>模板 ID 未配置、未配置 AppID/Secret、用户没授权（43101）时都**静默跳过**，
 *       绝不影响审批主流程；</li>
 *   <li>模板关键词各家不同，这里用「逻辑值 → 实际关键词」映射（{@code fangke.wx.subscribe.*}），
 *       换模板/调字段只改配置，不改代码；</li>
 *   <li>字段值按微信长度限制截断（thing 20 / name 10 / phrase 5 / character_string 32）。</li>
 * </ul>
 */
@Service
public class WxSubscribeService {

    private static final Logger log = LoggerFactory.getLogger(WxSubscribeService.class);
    private static final String SEND_URL =
            "https://api.weixin.qq.com/cgi-bin/message/subscribe/send?access_token=";
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /**
     * 一次来访的基础信息：与具体模板无关，模板用哪个由映射决定。
     */
    public record VisitInfo(String name, String no, String purpose,
                            String start, String end, String range) {
    }

    private final AppProperties props;
    private final WxacodeService wxacodeService;
    private final VisitorRepository visitorRepository;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final com.fasterxml.jackson.databind.ObjectMapper mapper =
            new com.fasterxml.jackson.databind.ObjectMapper();

    public WxSubscribeService(AppProperties props,
                              WxacodeService wxacodeService,
                              VisitorRepository visitorRepository) {
        this.props = props;
        this.wxacodeService = wxacodeService;
        this.visitorRepository = visitorRepository;
    }

    /** 是否可用：开关打开 + AppID/Secret 配置 + 至少配了一个模板 ID。 */
    public boolean configured() {
        AppProperties.Subscribe sub = props.getWx().getSubscribe();
        return sub.isEnabled() && wxacodeService.configured()
                && (!sub.getTodoTemplateId().isBlank() || !sub.getResultTemplateId().isBlank());
    }

    /**
     * 审批待办：按 openid 发给审批人。
     *
     * <p>2026-12-16：审批人是部门二维码 / 角色二维码绑定的微信（{@code wx_binding}），
     * 未必有员工档案（{@code employee_id} 为空），所以按绑定的 openid 直接发，不能再用 employeeId 反查。
     */
    public void sendTodo(String openid, VisitInfo info) {
        AppProperties.Subscribe sub = props.getWx().getSubscribe();
        if (!configured() || sub.getTodoTemplateId().isBlank() || openid == null || openid.isBlank()) {
            return;
        }
        Map<String, String> values = baseValues(info);
        values.put("progress", "待审批");
        values.put("now", MINUTE.format(LocalDateTime.now()));
        send("待办", sub.getTodoTemplateId(), sub.getTodoFields(), openid, values, sub.getPage());
    }

    /** 审批结果：发给访客（预约时绑定的微信）。 */
    public void sendResult(Long visitorId, VisitInfo info, boolean passed, String reason) {
        AppProperties.Subscribe sub = props.getWx().getSubscribe();
        if (!configured() || sub.getResultTemplateId().isBlank() || visitorId == null) {
            return;
        }
        visitorRepository.findWxOpenidById(visitorId).ifPresent(openid -> {
            Map<String, String> values = baseValues(info);
            values.put("result", passed ? "已通过" : "已驳回");
            values.put("progress", passed ? "已通过" : "已驳回");
            values.put("reason", reason == null ? "" : reason);
            values.put("now", MINUTE.format(LocalDateTime.now()));
            send("结果", sub.getResultTemplateId(), sub.getResultFields(), openid, values,
                    sub.getResultPage());
        });
    }

    /** 与模板无关的逻辑值；某个逻辑值在映射里配了空关键词就不下发。 */
    private Map<String, String> baseValues(VisitInfo info) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", nameValue(info.name()));
        values.put("no", info.no() == null ? "" : info.no());
        values.put("purpose", info.purpose() == null ? "" : info.purpose());
        values.put("start", info.start() == null ? "" : info.start());
        values.put("end", info.end() == null ? "" : info.end());
        values.put("range", info.range() == null ? "" : info.range());
        return values;
    }

    /**
     * 微信 {@code name} 类型只收「纯汉字（≤10）」或「纯字母/符号（≤20）」，带数字整条消息会被 47003 拒掉
     * （2026-12-16 实测：申请人叫「ZZ通知测试3」时微信直接报 argument invalid! data.name1.value invalid）。
     * 名字里混了数字就把数字去掉，别因为一个名字让整条提醒发不出去。
     */
    static String nameValue(String raw) {
        String value = raw == null ? "" : raw.trim();
        String cleaned = value.replaceAll("[0-9０-９]", "").trim();
        return cleaned.isEmpty() ? "访客" : cleaned;
    }

    private void send(String kind, String templateId, Map<String, String> fieldMap,
                      String openid, Map<String, String> values, String page) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            fieldMap.forEach((logical, key) -> {
                String value = values.get(logical);
                if (key != null && !key.isBlank() && value != null && !value.isBlank()) {
                    data.put(key, Map.of("value", truncate(key, value)));
                }
            });
            if (data.isEmpty()) {
                log.warn("订阅消息({})字段全空，跳过模板 {} 字段映射 {}", kind, templateId, fieldMap);
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("template_id", templateId);
            body.put("page", page);
            body.put("data", data);
            HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                            .uri(URI.create(SEND_URL + wxacodeService.accessToken()))
                            .timeout(Duration.ofSeconds(8))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    mapper.writeValueAsString(body), StandardCharsets.UTF_8))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            var node = mapper.readTree(resp.body() == null ? "{}" : resp.body());
            int errcode = node.path("errcode").asInt(0);
            if (errcode != 0) {
                // 43101：用户未授权/已用完一次性订阅；47003：模板参数与模板关键词不匹配 —— 都不该影响业务
                log.warn("订阅消息({})发送未成功 errcode={} errmsg={} openid={} template={} 请求={}",
                        kind, errcode, node.path("errmsg").asText(""), mask(openid), templateId,
                        mapper.writeValueAsString(body));
                return;
            }
            log.info("订阅消息({})已发送 openid={} template={}", kind, mask(openid), templateId);
        } catch (Exception e) {
            log.warn("订阅消息({})发送异常：{}", kind, e.getMessage());
        }
    }

    /** 按模板关键词前缀截断（微信对长度有限制，超长会 47003）。 */
    static String truncate(String key, String value) {
        String trimmed = value.trim();
        int limit = 32;
        if (key.startsWith("thing")) {
            limit = 20;
        } else if (key.startsWith("name")) {
            // 微信 name 类型：纯字母/符号 20 以内，中文（含中英混合）按中文名算 10 个字内
            limit = isAsciiOnly(trimmed) ? 20 : 10;
        } else if (key.startsWith("phrase")) {
            limit = 5;
        } else if (key.startsWith("number") || key.startsWith("amount") || key.startsWith("digit")) {
            limit = 32;
        }
        return trimmed.length() <= limit ? trimmed : trimmed.substring(0, limit);
    }

    private static boolean isAsciiOnly(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 0x7f) {
                return false;
            }
        }
        return true;
    }

    private String mask(String openid) {
        if (openid == null || openid.length() <= 8) {
            return "***";
        }
        return openid.substring(0, 4) + "***" + openid.substring(openid.length() - 4);
    }
}
