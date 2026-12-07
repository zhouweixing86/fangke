-- 部门显示顺序按甲方 2026-12-07 指定的口径固定下来（部门管理、员工下拉、导入模板统一按 sort_no, id 排序）：
--   1 处党委成员  2 办公室  3 物资管理科  4 安全保卫科  5 资产管理科
--   6 财务科      7 人力资源管理科      8 党委办公室  9 国有资产优化专班
-- 其余部门（客户、领导/客人等）统一排在这 9 个之后，按原有 id 顺序往下排。
-- 之后新增的部门由 DeptService 取 MAX(sort_no)+10，自然追加到最后。

UPDATE dept SET sort_no = CASE dept_name
        WHEN '处党委成员' THEN 1
        WHEN '办公室' THEN 2
        WHEN '物资管理科' THEN 3
        WHEN '安全保卫科' THEN 4
        WHEN '资产管理科' THEN 5
        WHEN '财务科' THEN 6
        WHEN '人力资源管理科' THEN 7
        WHEN '党委办公室' THEN 8
        WHEN '国有资产优化专班' THEN 9
    END
WHERE deleted_at IS NULL
  AND dept_name IN ('处党委成员', '办公室', '物资管理科', '安全保卫科', '资产管理科',
                    '财务科', '人力资源管理科', '党委办公室', '国有资产优化专班');

UPDATE dept SET sort_no = 100 + id
WHERE deleted_at IS NULL
  AND dept_name NOT IN ('处党委成员', '办公室', '物资管理科', '安全保卫科', '资产管理科',
                        '财务科', '人力资源管理科', '党委办公室', '国有资产优化专班');
