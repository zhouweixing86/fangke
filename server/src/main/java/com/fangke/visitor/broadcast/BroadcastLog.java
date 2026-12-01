package com.fangke.visitor.broadcast;

import java.time.LocalDateTime;

/**
 * 一条语音播报记录（broadcast_log）。
 *
 * @param bizType  1 人员 / 2 车辆
 * @param direction 1 进场 / 2 离场
 * @param status   0 排队 / 1 成功 / 2 失败 / 3 跳过
 */
public record BroadcastLog(
        Long id,
        int bizType,
        int direction,
        String personName,
        String personNo,
        String plateNo,
        String announceText,
        int status,
        Long ttsId,
        String deviceIds,
        String error,
        Integer costMs,
        LocalDateTime createdAt,
        LocalDateTime finishedAt) {

    public static final int BIZ_PERSON = 1;
    public static final int BIZ_VEHICLE = 2;

    public static final int DIR_IN = 1;
    public static final int DIR_OUT = 2;

    public static final int STATUS_PENDING = 0;
    public static final int STATUS_OK = 1;
    public static final int STATUS_FAIL = 2;
    public static final int STATUS_SKIP = 3;

    public static String statusText(int status) {
        return switch (status) {
            case STATUS_OK -> "成功";
            case STATUS_FAIL -> "失败";
            case STATUS_SKIP -> "跳过";
            default -> "排队中";
        };
    }

    public static String bizText(int bizType) {
        return bizType == BIZ_VEHICLE ? "车辆" : "人员";
    }

    public static String directionText(int direction) {
        return direction == DIR_OUT ? "离场" : "进场";
    }
}
