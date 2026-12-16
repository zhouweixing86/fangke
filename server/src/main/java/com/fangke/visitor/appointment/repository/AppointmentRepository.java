package com.fangke.visitor.appointment.repository;

import com.fangke.visitor.appointment.model.Appointment;
import com.fangke.visitor.appointment.model.AppointmentMate;

import java.util.List;
import java.util.Optional;

public interface AppointmentRepository {

    long insert(Appointment appointment);

    void update(Appointment appointment);

    void updateStatus(Long id, int status);

    Optional<Appointment> findByNo(String appointmentNo);

    Optional<Appointment> findById(Long id);

    List<Appointment> findByVisitor(Long visitorId, Integer status, int offset, int limit);

    long countByVisitor(Long visitorId, Integer status);

    /**
     * 按状态集合查访客自己的预约（小程序「我的预约」分类页签用）：
     * 待审批 = 10/20/25、已审批 = 30/35/40/60/70、已签离 = 50、已撤销 = 80/90。
     *
     * <p>默认实现走内存过滤（枚举小、测试替身够用）；生产实现见 JdbcAppointmentRepository，
     * 用 {@code status IN (...)} 直接在库里筛。
     */
    default List<Appointment> findByVisitorStatuses(Long visitorId, List<Integer> statuses, int offset, int limit) {
        if (statuses == null || statuses.isEmpty()) {
            return findByVisitor(visitorId, null, offset, limit);
        }
        if (statuses.size() == 1) {
            return findByVisitor(visitorId, statuses.get(0), offset, limit);
        }
        return findByVisitor(visitorId, null, 0, Integer.MAX_VALUE).stream()
                .filter(a -> statuses.contains(a.getStatus()))
                .skip(Math.max(offset, 0))
                .limit(Math.max(limit, 0))
                .toList();
    }

    default long countByVisitorStatuses(Long visitorId, List<Integer> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return countByVisitor(visitorId, null);
        }
        if (statuses.size() == 1) {
            return countByVisitor(visitorId, statuses.get(0));
        }
        return findByVisitor(visitorId, null, 0, Integer.MAX_VALUE).stream()
                .filter(a -> statuses.contains(a.getStatus()))
                .count();
    }

    /**
     * 「我的预约」归属集合（2026-12-16）：自己名下的访客档案（{@code visitorId}）
     * <b>加上</b> 自己微信提交的单（{@code wxOpenid}）。
     *
     * <p>以前只按访客档案查，而档案的 {@code wx_openid} 是单一槽位、谁提交谁抢占，
     * 结果原微信看不到自己的单、提交别人身份证的人反而继承了那人的全部历史。
     * 默认实现只在内存过滤 {@code findByVisitor}（测试替身够用，查不到跨档案的代约单）；
     * 生产实现见 {@link JdbcAppointmentRepository}（SQL 直接 OR）。
     */
    default List<Appointment> findByOwner(Long visitorId, String wxOpenid, List<Integer> statuses,
                                          int offset, int limit) {
        if (wxOpenid == null || wxOpenid.isBlank()) {
            return findByVisitorStatuses(visitorId, statuses, offset, limit);
        }
        return findByVisitorStatuses(visitorId, statuses, 0, Integer.MAX_VALUE).stream()
                .filter(a -> wxOpenid.equals(a.getWxOpenid()))
                .skip(Math.max(offset, 0))
                .limit(Math.max(limit, 0))
                .toList();
    }

    default long countByOwner(Long visitorId, String wxOpenid, List<Integer> statuses) {
        if (wxOpenid == null || wxOpenid.isBlank()) {
            return countByVisitorStatuses(visitorId, statuses);
        }
        return findByVisitorStatuses(visitorId, statuses, 0, Integer.MAX_VALUE).stream()
                .filter(a -> wxOpenid.equals(a.getWxOpenid()))
                .count();
    }

    /** 同一访客是否已有进行中的预约（BR-P 系列：不允许重复提交）。 */
    Optional<Appointment> findInProgress(Long visitorId);

    /**
     * 某访客当前仍"有效"的预约（待审批/待二级/已通过/可通行/已签到）。
     * 拉黑立即生效时用来批量撤销。
     */
    List<Appointment> findActiveByVisitor(Long visitorId);

    void insertMate(AppointmentMate mate);

    List<AppointmentMate> findMates(Long appointmentId);

    /** 当日最大单号（用于生成 A+yyyyMMdd+5位序号）。 */
    Optional<String> findMaxNoByPrefix(String prefix);

    /** 车辆通行（C-68）：某车牌在指定日期已授权（可通行/已签到）的预约单。 */
    /**
     * 车辆通行（C-68）：某车牌在指定日期已授权（可通行/已签到）的预约单。
     *
     * <p>默认返回空，方便测试替身只实现自己关心的方法；生产实现见 JdbcAppointmentRepository。
     */
    default List<Appointment> findByPlateNoOnDate(String plateNo, java.time.LocalDate date) {
        return List.of();
    }

    /**
     * 某天填了车牌、当前可通行的预约单（车闸车牌白名单来源之一，docs/18）。
     *
     * <p>默认返回空，方便测试替身；生产实现见 JdbcAppointmentRepository。
     */
    default List<Appointment> findPlateAppointmentsOnDate(java.time.LocalDate date) {
        return List.of();
    }

    /**
     * 到期未到访的预约（status ∈ {30 已通过, 35 可通行} 且 end_time 早于 before）。
     * 定时任务用：置为「已过期」并通知访客。
     */
    List<Long> findExpirableIds(java.time.LocalDateTime before, int limit);
}
