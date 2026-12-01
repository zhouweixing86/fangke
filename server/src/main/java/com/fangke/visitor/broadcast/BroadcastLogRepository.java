package com.fangke.visitor.broadcast;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 语音播报记录存取（broadcast_log）。 */
public interface BroadcastLogRepository {

    /** 落一条「排队」记录，返回主键；调用方拿到 id 后再回写结果。 */
    long insertPending(BroadcastLog log);

    /** 回写播报结果。 */
    void finish(long id, int status, Long ttsId, String deviceIds, String error, Integer costMs);

    /** 按日期倒序取记录（date 为空表示不限日期）。 */
    List<BroadcastLog> list(LocalDate date, int limit);

    /** 按主键取一条（测试播报回显用）。 */
    BroadcastLog findById(long id);

    /** 当日按状态统计，例如 {1: 32, 2: 1}。 */
    Map<Integer, Integer> stats(LocalDate date);
}
