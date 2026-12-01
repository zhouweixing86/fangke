-- =====================================================================
-- 整改第 22 项：来访区域绑定主责部门（部门二维码闭环的第一环）
--
-- 规则（甲方确认）：
--   1. 一个区域只绑一个部门，不做共绑；确需两部门共管由领导个人身份交叉绑定多个部门二维码。
--   2. 区域新增/修改时必须选择主责部门，否则不允许保存（由后端校验）。
--   3. 上线时 5 个区域先统一绑定「物资管理」，后续在区域管理页面调整即可。
-- =====================================================================

ALTER TABLE visit_dict
    ADD COLUMN dept_id BIGINT UNSIGNED NULL COMMENT '主责部门（仅 AREA 使用，整改第 22 项）' AFTER status,
    ADD KEY idx_dict_dept (dept_id);

-- 5 个存量区域先统一划归物资管理（甲方 2026-12-01 确认）；部门不存在时该语句不生效，不阻塞迁移
UPDATE visit_dict v
    JOIN dept d ON d.dept_name = '物资管理' AND d.deleted_at IS NULL
   SET v.dept_id = d.id
 WHERE v.dict_type = 'AREA'
   AND v.dept_id IS NULL;
