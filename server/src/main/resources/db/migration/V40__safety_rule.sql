-- 安全作业「十个必须」改为后台可配置（docs/03 C-117）
-- 之前写在后端常量里，客户要求能自己在管理端编辑后再展示给访客。

CREATE TABLE safety_rule (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    sort_no    INT             NOT NULL COMMENT '展示序号（1 开始，连续）',
    title      VARCHAR(255)    NOT NULL COMMENT '条目内容',
    updated_by BIGINT UNSIGNED NULL COMMENT '最后修改人 sys_user.id',
    updated_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_sort_no (sort_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='安全作业十个必须（后台可配置）';

INSERT INTO safety_rule (sort_no, title) VALUES
(1,  '特种作业、特种设备作业人员必须持证上岗。'),
(2,  '作业设备必须定期检验和维护保养，设备处于性能良好状态下才能作业。'),
(3,  '遇有高温、大风、雨雪等恶劣天气时必须进行安全评估，不具备安全作业条件不得作业。'),
(4,  '作业人员必须经安全教育和安全交底，不得违规作业。'),
(5,  '有限空间作业、动火作业等危险作业必须履行审批手续，未经审批不得擅自作业。'),
(6,  '作业人员必须按规定穿戴、使用劳动防护用品。'),
(7,  '作业区必须设立警戒标识或禁行标线，严格进出审查，非作业人员、车辆不得进入作业区域。'),
(8,  '国储、代储作业必须划分区域，避免交叉作业。'),
(9,  '作业现场必须落实安全监护，没有安全管理人员监护不准作业。'),
(10, '发现重大现实风险、安全隐患必须立即停止作业，不得冒险作业。');
