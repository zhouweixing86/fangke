package com.fangke.visitor.safety.service;

import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.safety.model.SafetyRule;
import com.fangke.visitor.safety.repository.SafetyRuleRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 安全作业「十个必须」：库为空回退常量、保存时清洗与校验（docs/03 C-117）。
 */
class SafetyRuleServiceTest {

    @Test
    void 库里没数据时回退到十条常量() {
        SafetyRuleRepository repository = mock(SafetyRuleRepository.class);
        when(repository.list()).thenReturn(List.of());
        when(repository.lastUpdatedAt()).thenReturn(Optional.empty());

        SafetyRuleService service = new SafetyRuleService(repository);
        List<SafetyRule> list = service.list();

        assertEquals(10, list.size());
        assertEquals(1, list.get(0).sortNo());
        assertEquals("2026-11-29", service.updatedAt());
    }

    @Test
    void 库里有数据时用库里的() {
        SafetyRuleRepository repository = mock(SafetyRuleRepository.class);
        when(repository.list()).thenReturn(List.of(new SafetyRule(1L, 1, "自定义一条")));

        SafetyRuleService service = new SafetyRuleService(repository);

        assertEquals(1, service.list().size());
        assertEquals("自定义一条", service.list().get(0).title());
    }

    @Test
    void 保存时去掉空白项并透传清洗后的内容() {
        SafetyRuleRepository repository = mock(SafetyRuleRepository.class);
        SafetyRuleService service = new SafetyRuleService(repository);

        service.save(List.of(" 第一条 ", "   ", "第二条"), 7L);

        verify(repository).replaceAll(List.of("第一条", "第二条"), 7L);
    }

    @Test
    void 空列表或全空白拒绝保存() {
        SafetyRuleRepository repository = mock(SafetyRuleRepository.class);
        SafetyRuleService service = new SafetyRuleService(repository);

        assertThrows(BusinessException.class, () -> service.save(List.of(), 1L));
        assertThrows(BusinessException.class, () -> service.save(List.of("  ", ""), 1L));
        verify(repository, never()).replaceAll(any(), any());
    }
}
