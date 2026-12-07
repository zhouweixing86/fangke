-- =====================================================================
-- 整改第 2 项：审批模板按部门 + 申请单记录审批部门（区域 → 部门 → 该部门模板）
--
-- 规则（甲方确认）：
--   1. 访客只能申请一个区域；区域绑一个主责部门（第 22 项）；
--   2. 审批取该部门的模板；部门没单独配时回退到全单位模板（GLOBAL）；
--   3. 已在途的申请单不受后续模板调整影响（模板在提交时快照到 approval_task）。
-- =====================================================================

ALTER TABLE approval_template
    ADD COLUMN dept_id BIGINT UNSIGNED NULL COMMENT '部门范围；NULL=全单位兜底' AFTER scope,
    ADD KEY idx_tpl_dept (dept_id, enabled);

-- 现网唯一一套模板是 GLOBAL（dept_id 为 NULL），保持兜底语义不变
UPDATE approval_template SET scope = 'GLOBAL' WHERE dept_id IS NULL AND scope IS NULL;

ALTER TABLE appointment
    ADD COLUMN dept_id BIGINT UNSIGNED NULL COMMENT '审批部门（提交时由来访区域推导）' AFTER area_id,
    ADD KEY idx_appt_dept (dept_id);
