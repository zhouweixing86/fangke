package com.fangke.visitor.approval.model;

import java.util.List;

/**
 * 审批流程快照节点（C-82）。
 *
 * <p>预约提交时把当时的模板（节点顺序、处理角色、门点限制、节点抄送）整条链存下来，
 * 之后管理员改模板**不影响在途单**：在途单永远按提交时的流程走完。
 */
public record FlowNode(int seq, String nodeName, String assigneeRole,
                       boolean allowEditGates, List<String> ccRoles,
                       /* 整改第 5 项：2 角色 / 1 指定人员；人员节点用 assigneeIds（逗号分隔的 sys_user id） */
                       int assigneeType, String assigneeIds) {

    /** 处理人类型常量（与 ApprovalNode 保持一致）。 */
    public static final int TYPE_PERSON = 1;
    public static final int TYPE_ROLE = 2;

    /** 兼容旧调用：只按角色走的历史快照。 */
    public FlowNode(int seq, String nodeName, String assigneeRole, boolean allowEditGates,
                    List<String> ccRoles) {
        this(seq, nodeName, assigneeRole, allowEditGates, ccRoles, TYPE_ROLE, null);
    }

    public boolean personNode() {
        return assigneeType == TYPE_PERSON;
    }

    /** 部门领导节点：由该部门二维码绑定人处理。 */
    public boolean deptNode() {
        return assigneeType == 4;
    }

    /** 人员节点的账号 id 列表；角色节点返回空。 */
    public List<Long> assigneeUserIds() {
        return splitIds(assigneeIds);
    }

    public static List<Long> splitIds(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(text.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(Long::valueOf).toList();
    }

    public static String joinIds(List<Long> ids) {
        return ids == null || ids.isEmpty() ? null
                : ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
    }

    /** 逗号分隔存库。 */
    public String ccRolesText() {
        return ccRoles == null || ccRoles.isEmpty() ? null : String.join(",", ccRoles);
    }

    public static List<String> splitRoles(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(text.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
    }
}
