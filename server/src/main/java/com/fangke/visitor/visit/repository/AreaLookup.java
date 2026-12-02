package com.fangke.visitor.visit.repository;

import java.util.Optional;

/**
 * 区域查询端口（C-75）：预约/审批需要「区域是否有效 + 名称」，但不需要来访登记整套能力。
 */
public interface AreaLookup {

    /** 启用的区域名称；区域不存在或已停用返回 empty。 */
    Optional<String> areaName(Long areaId);

    /**
     * 区域绑定的主责部门（整改第 2 项）：审批按「区域 → 部门 → 该部门模板」路由。
     *
     * <p>默认返回 null，测试替身可忽略；区域没绑部门时由审批层回退到全单位模板。
     */
    default Long deptIdOf(Long areaId) {
        return null;
    }

    /**
     * 来访事由绑定的审批部门（2026-12-02 调整）：由「事由」决定责任科室。
     *
     * <p>默认返回 null，测试替身可忽略。
     */
    default Long causeDeptIdOf(Long causeId) {
        return null;
    }

    /** 来访事由的审批部门集合（多选）；默认空。 */
    default java.util.List<Long> causeDeptIdsOf(Long causeId) {
        Long single = causeDeptIdOf(causeId);
        return single == null ? java.util.List.of() : java.util.List.of(single);
    }
}
