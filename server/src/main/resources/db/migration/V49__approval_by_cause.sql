-- =====================================================================
-- 审批部门从「来访区域」改挂到「来访事由」
--
-- 规则（2026-12-02 甲方确认）：
--   1. 由「来访事由」决定责任科室，事由字典上的 dept_id 就是「审批部门」；
--   2. 来访区域不再承担审批职责，其主责部门字段作废（保留列，不再使用）；
--   3. 申请单要记住事由，便于审批按事由路由与追溯。
-- =====================================================================

ALTER TABLE appointment
    ADD COLUMN cause_id BIGINT UNSIGNED NULL COMMENT '来访事由（visit_dict CAUSE）' AFTER area_id,
    ADD KEY idx_appt_cause (cause_id);

-- 现网 5 个区域原来都挂「物资管理」，先把这个部门搬到现有事由上，避免切换后申请无审批人
UPDATE visit_dict
   SET dept_id = (SELECT d.id FROM dept d WHERE d.dept_name = '物资管理' AND d.deleted_at IS NULL LIMIT 1)
 WHERE dict_type = 'CAUSE' AND dept_id IS NULL;

-- 区域不再绑部门
UPDATE visit_dict SET dept_id = NULL WHERE dict_type = 'AREA';
