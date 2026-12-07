package com.fangke.visitor.safety.service;

import com.fangke.visitor.admin.repository.AdminConfigRepository;
import com.fangke.visitor.admin.service.ConfigAdminService;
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
 * 安全作业「十个必须」：后台可编辑，小程序与管理端共用同一份内容（docs/03 C-117 / C-124）。
 *
 * <p>标题存在 {@code sys_config}（key = {@code safety.title}），正文存在 {@code safety_rule}；
 * 库里没有数据时回退到代码常量 {@link SafetyRules}，保证首次部署/清库后页面不空。
 */
@Service
public class SafetyRuleService {

    private static final Logger log = LoggerFactory.getLogger(SafetyRuleService.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int MAX_ITEMS = 50;
    /** 标题上限：支持回车换行，放宽到 120 字。 */
    private static final int MAX_TITLE = 120;
    /** 单条正文上限（支持手动换行，放宽到 500 字）。 */
    private static final int MAX_TEXT = 500;

    /** 标题的配置项 key（已登记在 {@link ConfigAdminService} 的白名单里）。 */
    public static final String TITLE_KEY = "safety.title";

    /** 底部提示语的配置项 key（整改第 18 项）。 */
    public static final String FOOTER_KEY = "safety.footer";

    private final SafetyRuleRepository repository;
    private final AdminConfigRepository configRepository;
    private final ConfigAdminService configService;

    public SafetyRuleService(SafetyRuleRepository repository, AdminConfigRepository configRepository,
                             ConfigAdminService configService) {
        this.repository = repository;
        this.configRepository = configRepository;
        this.configService = configService;
    }

    /** 标题：后台配置优先，没配过就用代码里的默认标题。 */
    public String title() {
        return configRepository.find(TITLE_KEY)
                .map(AdminConfigRepository.Row::configValue)
                .map(String::trim)
                .filter(text -> !text.isEmpty())
                .orElse(SafetyRules.TITLE);
    }

    /**
     * 底部提示语（整改第 18 项）：后台配置优先，没配过就用代码里的默认文案。
     *
     * <p>和小程序页脚写死的区别：客户改管理规定不用发版。
     */
    public String footer() {
        return configRepository.find(FOOTER_KEY)
                .map(AdminConfigRepository.Row::configValue)
                .map(String::trim)
                .filter(text -> !text.isEmpty())
                .orElse(SafetyRules.FOOTER);
    }

    /** 保存底部提示语；传空串表示恢复默认。 */
    @Transactional
    public void saveFooter(String footer, Long operatorId) {
        String text = footer == null ? "" : footer.trim();
        if (text.length() > 200) {
            throw new BusinessException(ErrorCode.PARAM_TOO_LONG, "底部提示语最长 200 字");
        }
        configService.save(FOOTER_KEY, text, "安全作业须知底部提示语（留空=默认）", operatorId);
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

    /** 整份覆盖保存（序号由后端重排），标题保持不变。 */
    @Transactional
    public void save(List<SafetyRuleRepository.Item> items, Long operatorId) {
        save(null, items, operatorId);
    }

    /**
     * 整份覆盖保存：标题（可为空=沿用当前标题）+ 条目。
     *
     * <p>标题也允许改，避免「换个单位名就得改代码重新发版」；改完小程序与管理端同时生效。
     * 条目支持手动换行，编号可自定义或留空（不显示）。
     */
    @Transactional
    public void save(String title, List<SafetyRuleRepository.Item> items, Long operatorId) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "至少保留一条内容");
        }
        if (items.size() > MAX_ITEMS) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "最多 " + MAX_ITEMS + " 条");
        }
        List<SafetyRuleRepository.Item> cleaned = new ArrayList<>();
        for (SafetyRuleRepository.Item raw : items) {
            String text = raw == null || raw.text() == null ? "" : raw.text().trim();
            if (text.isEmpty()) {
                continue;
            }
            if (text.length() > MAX_TEXT) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "单条内容不能超过 " + MAX_TEXT + " 字");
            }
            String label = raw.noLabel() == null ? null : raw.noLabel().trim();
            if (label != null && label.length() > 16) {
                throw new BusinessException(ErrorCode.PARAM_TOO_LONG, "编号最长 16 字");
            }
            cleaned.add(new SafetyRuleRepository.Item(label, text));
        }
        if (cleaned.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_MISSING, "至少保留一条内容");
        }
        if (title != null) {
            String text = title.trim();
            if (text.length() > MAX_TITLE) {
                throw new BusinessException(ErrorCode.PARAM_TOO_LONG, "标题不能超过 " + MAX_TITLE + " 字");
            }
            // 传空字符串表示「恢复默认标题」：存空值，title() 会回退到常量
            configService.save(TITLE_KEY, text, "安全作业十个必须标题", operatorId);
        }
        repository.replaceAll(cleaned, operatorId);
        log.info("安全作业十个必须已更新：{} 条，标题「{}」，操作人={}", cleaned.size(), title(), operatorId);
    }
}
