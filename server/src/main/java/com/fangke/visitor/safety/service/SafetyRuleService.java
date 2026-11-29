package com.fangke.visitor.safety.service;

import com.fangke.visitor.common.BusinessException;
import com.fangke.visitor.common.ErrorCode;
import com.fangke.visitor.common.SafetyRules;
import com.fangke.visitor.safety.model.SafetyRule;
import com.fangke.visitor.safety.repository.SafetyRuleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 安全作业「十个必须」：后台可编辑，小程序与管理端共用同一份内容（docs/03 C-117）。
 *
 * <p>库里没有数据时回退到代码常量 {@link SafetyRules}，保证首次部署/清库后页面不空。
 */
@Service
public class SafetyRuleService {

    private static final Logger log = LoggerFactory.getLogger(SafetyRuleService.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int MAX_ITEMS = 50;

    private final SafetyRuleRepository repository;

    public SafetyRuleService(SafetyRuleRepository repository) {
        this.repository = repository;
    }

    /** 标题（固定文案）。 */
    public String title() {
        return SafetyRules.TITLE;
    }

    /** 当前生效的条目：优先库里的，空则回退常量。 */
    public List<SafetyRule> list() {
        List<SafetyRule> rows = repository.list();
        if (!rows.isEmpty()) {
            return rows;
        }
        List<SafetyRule> fallback = new ArrayList<>();
        for (SafetyRules.Rule rule : SafetyRules.RULES) {
            fallback.add(new SafetyRule(0L, rule.no(), rule.title()));
        }
        return fallback;
    }

    /** 更新日期：取库里最后修改时间，没数据就用常量里的日期。 */
    public String updatedAt() {
        return repository.lastUpdatedAt()
                .map(DAY::format)
                .orElse(SafetyRules.UPDATED_AT);
    }

    /** 整份覆盖保存（序号由后端重排）。 */
    @Transactional
    public void save(List<String> titles, Long operatorId) {
        if (titles == null || titles.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "至少保留一条内容");
        }
        if (titles.size() > MAX_ITEMS) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "最多 " + MAX_ITEMS + " 条");
        }
        List<String> cleaned = new ArrayList<>();
        for (String raw : titles) {
            String text = raw == null ? "" : raw.trim();
            if (text.isEmpty()) {
                continue;
            }
            if (text.length() > 255) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "单条内容不能超过 255 字：" + text);
            }
            cleaned.add(text);
        }
        if (cleaned.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "至少保留一条内容");
        }
        repository.replaceAll(cleaned, operatorId);
        log.info("安全作业十个必须已更新：{} 条，操作人={}", cleaned.size(), operatorId);
    }
}
