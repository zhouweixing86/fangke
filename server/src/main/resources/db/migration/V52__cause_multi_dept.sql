-- 来访事由的审批部门支持多选：多个部门同时收到待办，任一部门通过即办结（或签）。
-- dept_id 保留为「第一个部门」，用于兼容按部门取审批模板；dept_ids 才是完整集合。

ALTER TABLE visit_dict
    ADD COLUMN dept_ids VARCHAR(255) NULL COMMENT '审批部门（多选，逗号分隔）' AFTER dept_id;

UPDATE visit_dict
   SET dept_ids = CAST(dept_id AS CHAR)
 WHERE dept_id IS NOT NULL AND (dept_ids IS NULL OR dept_ids = '');

ALTER TABLE appointment
    ADD COLUMN dept_ids VARCHAR(255) NULL COMMENT '审批部门集合（提交时快照，逗号分隔）' AFTER dept_id;

UPDATE appointment
   SET dept_ids = CAST(dept_id AS CHAR)
 WHERE dept_id IS NOT NULL AND (dept_ids IS NULL OR dept_ids = '');
