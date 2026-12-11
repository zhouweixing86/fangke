package com.fangke.visitor.employee.dto;

import com.fangke.visitor.employee.model.Employee;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 员工列表/详情返回体。
 *
 * <p>手机号与身份证号同时给两份：{@code phoneMask}/{@code idCardMask} 脱敏值（对外/日志用），
 * {@code phone}/{@code idCard} **明文**（管理端列表与编辑表单直接显示，2026-12-07 甲方要求）。
 */
public record EmployeeView(
        Long id,
        String personNo,
        String name,
        Long deptId,
        String deptName,
        String title,
        String phoneMask,
        String idCardMask,
        /** 明文手机号（仅管理端可见；出口与导出同源） */
        String phone,
        /** 明文身份证号（仅管理端可见） */
        String idCard,
        int status,
        String statusText,
        LocalDate validFrom,
        LocalDate validTo,
        /** 软删除时间（删除历史列表显示）；未删除为空 */
        LocalDateTime deletedAt,
        int faceStatus,
        String faceStatusText,
        boolean canPassByFace,
        String remark,
        String plateNo,
        /** 全部车牌（一人多车，2026-12-11）；第一条与 {@code plateNo} 相同 */
        List<String> plates) {

    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 只出脱敏值（无解密能力时用）。 */
    public static EmployeeView of(Employee e) {
        return of(e, null, null);
    }

    /** 带明文手机号/身份证号。 */
    public static EmployeeView of(Employee e, String phone, String idCard) {
        return of(e, phone, idCard, e.getPlateNo() == null ? List.of() : List.of(e.getPlateNo()));
    }

    /** 带明文手机号/身份证号 + 全部车牌（一人多车）。 */
    public static EmployeeView of(Employee e, String phone, String idCard, List<String> plates) {
        List<String> all = plates == null || plates.isEmpty()
                ? (e.getPlateNo() == null ? List.of() : List.of(e.getPlateNo()))
                : plates;
        return new EmployeeView(
                e.getId(),
                e.getPersonNo(),
                e.getName(),
                e.getDeptId(),
                e.getDeptName(),
                e.getTitle(),
                e.getPhoneMask(),
                e.getIdCardMask(),
                phone == null ? "" : phone,
                idCard == null ? "" : idCard,
                e.getStatus(),
                statusText(e.getStatus()),
                e.getValidFrom(),
                e.getValidTo(),
                e.getDeletedAt(),
                e.getFaceStatus(),
                faceStatusText(e.getFaceStatus()),
                e.canPassByFace(LocalDate.now()),
                e.getRemark(),
                e.getPlateNo(),
                List.copyOf(all));
    }

    private static String statusText(int status) {
        return switch (status) {
            case Employee.STATUS_ACTIVE -> "在职";
            case Employee.STATUS_PENDING_REVIEW -> "待复核";
            case Employee.STATUS_DISABLED -> "停用";
            default -> "未知";
        };
    }

    private static String faceStatusText(int faceStatus) {
        return switch (faceStatus) {
            case Employee.FACE_NONE -> "无照片";
            case Employee.FACE_UPLOADED -> "已上传";
            case Employee.FACE_SYNCING -> "下发中";
            case Employee.FACE_EFFECTIVE -> "已生效";
            default -> "未知";
        };
    }

    /** 便于日志/导出时格式化日期。 */
    public String validRange() {
        String from = validFrom == null ? "" : validFrom.format(D);
        String to = validTo == null ? "" : validTo.format(D);
        return from + "~" + to;
    }
}
