-- C-132 语音播报：人员/车辆通行后调 IP 网络广播系统播报「谁进/出厂区」。
-- 一条记录 = 一次播报尝试；失败原因留在 error 里，便于现场排查（广播系统掉线、TTS 合成失败等）。

CREATE TABLE IF NOT EXISTS broadcast_log
(
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    biz_type      TINYINT         NOT NULL COMMENT '1 人员（人脸/刷卡/扫码） 2 车辆',
    direction     TINYINT         NOT NULL COMMENT '1 进场 2 离场',
    person_name   VARCHAR(64)     NULL COMMENT '播报里用的人名',
    person_no     VARCHAR(20)     NULL COMMENT '人员编号（人员播报时）',
    plate_no      VARCHAR(16)     NULL COMMENT '车牌（车辆播报时）',
    announce_text VARCHAR(200)    NOT NULL COMMENT '实际播报的文本',
    status        TINYINT         NOT NULL DEFAULT 0 COMMENT '0 排队 1 成功 2 失败 3 跳过（未启用/冷却中）',
    tts_id        BIGINT          NULL COMMENT '广播系统预设文本 id',
    device_ids    VARCHAR(128)    NULL COMMENT '播报终端 device_id',
    error         VARCHAR(255)    NULL COMMENT '失败原因',
    cost_ms       INT             NULL COMMENT '从触发到播报返回耗时',
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    finished_at   DATETIME(3)     NULL,
    PRIMARY KEY (id),
    KEY idx_broadcast_log_created (created_at),
    KEY idx_broadcast_log_status (status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT '语音播报记录';
