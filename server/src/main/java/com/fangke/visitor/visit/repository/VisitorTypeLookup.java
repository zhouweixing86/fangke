package com.fangke.visitor.visit.repository;

import java.util.List;

/**
 * 来访类型查询端口（C-130）：预约提交时按「基础字典 → 来访类型」的启用项校验，
 * 不需要来访登记整套能力。
 */
public interface VisitorTypeLookup {

    /** 已启用的来访类型名称（按排序）；没有配置时返回空列表，由调用方走默认兜底。 */
    List<String> enabledVisitorTypes();
}
