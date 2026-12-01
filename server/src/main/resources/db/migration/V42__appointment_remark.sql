-- C-131 出入库登记台账字段对齐：预约单增加「备注」（访客进库前填写）。
-- 与《功能说明》台账口径一致：姓名/单位/手机号/申请理由/入库时间/出库时间(自动)/备注。

ALTER TABLE appointment
    ADD COLUMN remark VARCHAR(255) NULL COMMENT '备注（访客申请时填写）' AFTER department;
