package com.fangke.visitor.safety.service;

import com.fangke.visitor.admin.repository.AdminConfigRepository;
import com.fangke.visitor.admin.service.ConfigAdminService;
import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.SafetyRules;
import com.fangke.visitor.safety.model.SafetyRule;
import com.fangke.visitor.safety.repository.SafetyRuleRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 安全作业「十个必须」：库为空回退常量、标题可配置、保存时清洗与校验（docs/03 C-117 / C-124）。
 */
class SafetyRuleServiceTest {

    private final SafetyRuleRepository repository = mock(SafetyRuleRepository.class);
    private final AdminConfigRepository configRepository = mock(AdminConfigRepository.class);
    private final ConfigAdminService configService = mock(ConfigAdminService.class);
    private final SafetyRuleService service =
            new SafetyRuleService(repository, configRepository, configService);

    @Test
    void 库里没数据时回退到十条常量() {
        when(repository.list()).thenReturn(List.of());
        when(repository.lastUpdatedAt()).thenReturn(Optional.empty());

        List<SafetyRule> list = service.list();

        assertEquals(10, list.size());
        assertEquals(1, list.get(0).sortNo());
        assertEquals("2026-11-29", service.updatedAt());
    }

    @Test
    void 库里有数据时用库里的() {
        when(repository.list()).thenReturn(List.of(new SafetyRule(1L, 1, "自定义一条")));

        assertEquals(1, service.list().size());
        assertEquals("自定义一条", service.list().get(0).title());
    }

    @Test
    void 标题没配过时用默认标题() {
        when(configRepository.find(SafetyRuleService.TITLE_KEY)).thenReturn(Optional.empty());

        assertEquals(SafetyRules.TITLE, service.title());
    }

    @Test
    void 标题配过时用配置的标题() {
        when(configRepository.find(SafetyRuleService.TITLE_KEY))
                .thenReturn(Optional.of(new AdminConfigRepository.Row(
                        SafetyRuleService.TITLE_KEY, "  某某单位安全作业“十个必须”  ", false, "", 1L, null)));

        assertEquals("某某单位安全作业“十个必须”", service.title());
    }

    @Test
    void 保存时去掉空白项并透传清洗后的内容() {
        service.save(java.util.List.of(
                new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, " 第一条 "),
                new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "   "),
                new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "第二条")), 7L);

        verify(repository).replaceAll(List.of(
                new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "第一条"),
                new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "第二条")), 7L);
        // 没传标题就不动配置，避免只想改条目时把标题清空
        verify(configService, never()).save(any(), any(), any(), any());
    }

    @Test
    void 保存标题时写入配置并保留条目() {
        service.save("  某某单位安全作业“十个必须”  ", List.of(new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "第一条")), 7L);

        verify(configService).save(eq(SafetyRuleService.TITLE_KEY),
                eq("某某单位安全作业“十个必须”"), any(), eq(7L));
        verify(repository).replaceAll(List.of(new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "第一条")), 7L);
    }

    @Test
    void 标题过长拒绝保存() {
        assertThrows(BusinessException.class, () -> service.save("标".repeat(121), List.of(new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "第一条")), 1L));
        verify(repository, never()).replaceAll(any(), any());
    }

    @Test
    void 空列表或全空白拒绝保存() {
        assertThrows(BusinessException.class, () -> service.save(java.util.List.<com.fangke.visitor.safety.repository.SafetyRuleRepository.Item>of(), 1L));
        assertThrows(BusinessException.class, () -> service.save(java.util.List.of(new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "  "), new com.fangke.visitor.safety.repository.SafetyRuleRepository.Item(null, "")), 1L));
        verify(repository, never()).replaceAll(any(), any());
    }
}
