package com.fangke.visitor.employee.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 员工新增/编辑请求。证件号与手机号传明文，服务端加密后落库。
 *
 * @param plateNo 主车牌（第一个车牌，兼容旧的单车牌调用方与导出/导入模板）
 * @param plates  全部车牌（一人多车，2026-12-11）；为 null 时按 {@code plateNo} 单辆处理
 */
public record EmployeeRequest(
        String empNo,
        String name,
        Long deptId,
        Long leaderId,
        String title,
        String phone,
        String idCard,
        LocalDate validFrom,
        LocalDate validTo,
        String remark,
        String plateNo,
        List<String> plates) {

    /** 兼容只传一个车牌的旧调用方（Excel 导入、老版本前端）。 */
    public EmployeeRequest(String empNo, String name, Long deptId, Long leaderId, String title,
                           String phone, String idCard, LocalDate validFrom, LocalDate validTo,
                           String remark, String plateNo) {
        this(empNo, name, deptId, leaderId, title, phone, idCard, validFrom, validTo, remark, plateNo, null);
    }
}
