-- 门点类型改为手工输入：内部仍保留 gate_type（待分配等系统语义依赖它），
-- 界面填写的文字存 type_name，展示时优先用 type_name。
ALTER TABLE gate
    ADD COLUMN type_name VARCHAR(32) NULL COMMENT '门点类型（手工输入，可为空）' AFTER gate_type;
