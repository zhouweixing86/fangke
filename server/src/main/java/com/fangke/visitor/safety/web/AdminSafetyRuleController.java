package com.fangke.visitor.safety.web;

import com.fangke.visitor.common.ApiResponse;
import com.fangke.visitor.safety.model.SafetyRule;
import com.fangke.visitor.safety.service.SafetyRuleService;
import com.fangke.visitor.security.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端：安全作业「十个必须」的查看与编辑（docs/03 C-117）。
 *
 * <p>查看：有 {@code visit:read} 权限即可；编辑只给 ADMIN（RoleGuard 校验）。
 * 保存是**整份覆盖**：前端把当前所有条目按顺序传上来，序号由后端重排。
 */
@RestController
@RequestMapping("/api/admin/safety")
public class AdminSafetyRuleController {

    private final SafetyRuleService service;

    public AdminSafetyRuleController(SafetyRuleService service) {
        this.service = service;
    }

    /** 编辑页数据：标题 + 更新日期 + 条目。 */
    @GetMapping("/rules")
    public ApiResponse<Map<String, Object>> list() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("title", service.title());
        view.put("footer", service.footer());
        view.put("updatedAt", service.updatedAt());
        view.put("items", service.list().stream().map(this::toView).toList());
        return ApiResponse.ok(view);
    }

    /** 整份保存：title 为标题（传空串=恢复默认标题），items 为按顺序排列的内容数组。 */
    @PutMapping("/rules")
    public ApiResponse<Map<String, Object>> save(@RequestBody SaveRequest body, HttpServletRequest request) {
        RoleGuard.requireAdmin(request);
        List<com.fangke.visitor.safety.repository.SafetyRuleRepository.Item> items = new ArrayList<>();
        if (body != null && body.items() != null) {
            for (Object raw : body.items()) {
                if (raw == null) {
                    continue;
                }
                // 兼容两种格式：纯字符串（老前端）/ {no, text}（新前端，编号可自定义）
                if (raw instanceof String s) {
                    items.add(new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, s));
                } else if (raw instanceof Map<?, ?> map) {
                    Object no = map.get("no");
                    Object text = map.get("text");
                    items.add(new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(
                            no == null ? null : String.valueOf(no),
                            text == null ? null : String.valueOf(text)));
                }
            }
        }
        service.save(body == null ? null : body.title(), items, RoleGuard.currentUserId(request));
        service.saveFooter(body == null ? null : body.footer(), RoleGuard.currentUserId(request));
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("count", service.list().size());
        view.put("title", service.title());
        view.put("footer", service.footer());
        view.put("updatedAt", service.updatedAt());
        return ApiResponse.ok(view);
    }

    private Map<String, Object> toView(SafetyRule rule) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", rule.id());
        item.put("no", rule.sortNo());
        item.put("noLabel", rule.displayNo());
        item.put("title", rule.title());
        return item;
    }

    /** 保存请求体：标题 + 底部提示语 + 按顺序排列的内容数组（元素可以是字符串或 {no,text}）。 */
    public record SaveRequest(String title, String footer, List<Object> items) {
    }
}
