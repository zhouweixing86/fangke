package com.fangke.visitor.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 「安全作业十个必须」内容校验：条数、编号连续、文案非空（docs/03 C-116）。
 */
class SafetyRulesTest {

    @Test
    void 必须是十条且编号连续() {
        assertEquals(10, SafetyRules.RULES.size());
        for (int i = 0; i < SafetyRules.RULES.size(); i++) {
            assertEquals(i + 1, SafetyRules.RULES.get(i).no());
            assertFalse(SafetyRules.RULES.get(i).title().isBlank());
        }
    }

    @Test
    void 首末条文案与甲方原文一致() {
        assertTrue(SafetyRules.RULES.get(0).title().startsWith("特种作业、特种设备作业人员必须持证上岗"));
        assertTrue(SafetyRules.RULES.get(9).title().startsWith("发现重大现实风险、安全隐患必须立即停止作业"));
        assertTrue(SafetyRules.TITLE.contains("十个必须"));
    }
}
