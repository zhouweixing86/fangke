package com.fangke.visitor.vehicle.repository;

import com.fangke.visitor.vehicle.model.VehicleEvent;

import java.time.LocalDate;
import java.util.List;

public interface VehicleEventRepository {

    /**
     * 车辆通行记录查询条件（docs/03 C-124：管理端「车辆记录」页面用）。
     *
     * @param plateNo      车牌模糊匹配
     * @param matchedType  1 员工 / 2 访客 / 0 未匹配（null 不限）
     * @param direction    0 出场 / 1 进场（null 不限）
     * @param resultStatus 1 放行 / 0 拒绝（null 不限）
     * @param keyword      车牌 / 姓名 / 人员编号 模糊匹配
     */
    record Query(LocalDate from, LocalDate to, String plateNo, Integer matchedType, Integer direction,
                 Long gateId, Integer resultStatus, String keyword) {
    }

    /** 幂等写入（同一 event_uuid 只落一条）；返回 true 表示新写入。 */
    boolean insertIfAbsent(VehicleEvent event);

    List<VehicleEvent> search(Query query, int offset, int limit);

    long count(Query query);
}
