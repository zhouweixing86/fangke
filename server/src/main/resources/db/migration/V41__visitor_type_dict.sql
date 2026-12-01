-- C-130 来访类型可配置：小程序预约页的「来访类型」改由基础字典维护（管理端「基础字典 → 来访类型」）。
-- 默认种下原有三项（商务 / 施工 / 送货），保证升级后行为不变；后台可增删/停用/改名。

INSERT IGNORE INTO visit_dict (dict_type, name, sort, remark) VALUES
  ('VISITOR_TYPE', '商务', 1, NULL),
  ('VISITOR_TYPE', '施工', 2, NULL),
  ('VISITOR_TYPE', '送货', 3, NULL);
