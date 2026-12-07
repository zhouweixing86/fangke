package com.fangke.visitor.visit.model;

/**
 * 基础字典（V26）：事由 / 区域 / 岗位 / 来访类型，一套表用 {@code dictType} 区分。
 *
 * <p>对齐参考站「事由信息 / 区域信息 / 岗位管理」三个菜单；访客登记时下拉选用。
 */
public record VisitDict(Long id, String dictType, String name, int sort, int status, String remark,
                        Long deptId, String deptName,
                        /** 审批部门多选（逗号分隔的 id）；为空时回退 deptId */
                        String deptIds,
                        /** 审批部门名称（多个用「、」连接），仅展示用 */
                        String deptNames) {

    /** 审批部门 id 列表：优先 deptIds，其次单个 deptId。 */
    public java.util.List<Long> deptIdList() {
        String raw = deptIds == null || deptIds.isBlank()
                ? (deptId == null ? "" : String.valueOf(deptId))
                : deptIds;
        if (raw.isBlank()) {
            return java.util.List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(Long::valueOf).toList();
    }

    public static final String TYPE_CAUSE = "CAUSE";
    public static final String TYPE_AREA = "AREA";
    public static final String TYPE_POST = "POST";
    /** 来访类型（C-130）：小程序预约页「来访类型」下拉，管理端「基础字典 → 来访类型」维护。 */
    public static final String TYPE_VISITOR_TYPE = "VISITOR_TYPE";

    public static boolean validType(String type) {
        return TYPE_CAUSE.equals(type) || TYPE_AREA.equals(type) || TYPE_POST.equals(type)
                || TYPE_VISITOR_TYPE.equals(type);
    }
}
