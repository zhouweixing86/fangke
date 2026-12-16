package com.fangke.visitor.wxbind.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * application.yml 里订阅消息关键词映射的键必须被解析成字符串。
 *
 * <p>2026-12-16 线上踩到：YAML 1.1 把裸写的 {@code no:} 解析成布尔 false，
 * 结果 todo-fields.no / result-fields.no 两行映射没绑定上，用的还是代码里的默认值
 * （character_string2），而线上模板的字段叫 character_string23 / character_string4，
 * 微信直接回 47003 argument invalid。
 */
class ApplicationYmlSubscribeFieldsTest {

    @Test
    @DisplayName("订阅消息字段映射的 no 键是字符串 key（不是 YAML 布尔 false）")
    void subscribeFieldMapKeysAreStrings() throws Exception {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yml"));
        Map<String, Object> flat = new HashMap<>();
        for (PropertySource<?> source : sources) {
            if (source instanceof EnumerablePropertySource<?> enumerable) {
                for (String name : enumerable.getPropertyNames()) {
                    flat.put(name, enumerable.getProperty(name));
                }
            }
        }

        assertTrue(flat.containsKey("fangke.wx.subscribe.todo-fields.no"),
                "todo-fields 的 no 键必须加引号，否则会被 YAML 当成布尔 false");
        assertTrue(flat.containsKey("fangke.wx.subscribe.result-fields.no"),
                "result-fields 的 no 键必须加引号，否则会被 YAML 当成布尔 false");
        assertFalse(flat.containsKey("fangke.wx.subscribe.todo-fields.false"));
        assertFalse(flat.containsKey("fangke.wx.subscribe.result-fields.false"));
        assertEquals("${WX_SUB_TODO_NO:character_string2}", flat.get("fangke.wx.subscribe.todo-fields.no"));
        assertEquals("${WX_SUB_RESULT_NO:character_string2}", flat.get("fangke.wx.subscribe.result-fields.no"));
    }
}
