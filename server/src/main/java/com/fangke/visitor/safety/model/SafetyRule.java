package com.fangke.visitor.safety.model;

/**
 * 安全作业「十个必须」的一条（后台可配置，见 V40 / V53）。
 *
 * @param id      主键（兜底常量时为 0）
 * @param sortNo  排序号，从 1 开始（决定展示顺序）
 * @param noLabel 自定义编号：{@code null}=用默认序号；空串=不显示编号
 * @param title   内容（支持换行）
 */
public record SafetyRule(Long id, int sortNo, String noLabel, String title) {

    /** 兼容旧调用（没有自定义编号）。 */
    public SafetyRule(Long id, int sortNo, String title) {
        this(id, sortNo, null, title);
    }

    /** 展示用编号：null → 默认序号；空串 → 不显示（前端据此隐藏编号）。 */
    public String displayNo() {
        return noLabel == null ? String.valueOf(sortNo) : noLabel;
    }
}
