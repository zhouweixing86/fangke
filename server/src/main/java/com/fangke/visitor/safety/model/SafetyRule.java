package com.fangke.visitor.safety.model;

/**
 * 安全作业「十个必须」的一条（后台可配置，见 V40）。
 *
 * @param id     主键（兜底常量时为 0）
 * @param sortNo 展示序号，从 1 开始
 * @param title  内容
 */
public record SafetyRule(Long id, int sortNo, String title) {
}
