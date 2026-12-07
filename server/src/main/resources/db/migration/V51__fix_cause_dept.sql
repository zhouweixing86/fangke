-- 修正：现网部门名已改为「物资管理科」，V49 按精确名「物资管理」匹配不到，导致事由没有审批部门。
-- 这里按前缀匹配补一次（幂等：只填空值）。
UPDATE visit_dict v
  JOIN dept d ON d.dept_name LIKE '物资管理%' AND d.deleted_at IS NULL
   SET v.dept_id = d.id
 WHERE v.dict_type = 'CAUSE' AND v.dept_id IS NULL;
