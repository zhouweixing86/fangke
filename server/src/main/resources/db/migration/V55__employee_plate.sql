-- 一人多车（甲方 2026-12-11）：
-- 一个员工可以登记多辆车牌，车闸识别到任意一辆都要落到该员工名下。
-- employee.plate_no 保留为「主车牌」（第一个），历史导出/旧逻辑不受影响；
-- employee_plate 存全部车牌，plate_no 全局唯一（同一车牌不能挂两个人，否则通行记录会归属不清）。

CREATE TABLE IF NOT EXISTS employee_plate (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    employee_id BIGINT UNSIGNED NOT NULL COMMENT '员工 id（employee.id）',
    plate_no    VARCHAR(16)     NOT NULL COMMENT '车牌（大写、去空格）',
    created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_employee_plate (plate_no),
    KEY idx_employee_plate_employee (employee_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='员工车辆（一人多车）';

-- 已有主车牌回填；历史数据里若出现同一车牌挂多人，保留 id 最小的那条（INSERT IGNORE 语义）
INSERT IGNORE INTO employee_plate (employee_id, plate_no)
SELECT id, plate_no
FROM employee
WHERE deleted_at IS NULL
  AND plate_no IS NOT NULL
  AND plate_no <> ''
ORDER BY id;
