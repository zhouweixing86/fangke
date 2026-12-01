-- =====================================================================
-- 整改第 5 项：审批节点支持「指定人员」审核（原来只能按角色）
--
-- 说明：
--   1. 节点处理方式二选一：assignee_type=2 角色（默认，行为不变）/ 1 指定后台账号；
--   2. 人员在 approval_node_user 里维护，一个节点可配多人（任一人通过即办结，与"或签"一致）；
--   3. 在途单靠 appointment_flow 快照走完，所以快照也要带上处理人，否则改模板会影响在途单；
--   4. assignee_role 改为可空：人员节点没有角色。
-- =====================================================================

CREATE TABLE approval_node_user (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    node_id    BIGINT UNSIGNED NOT NULL,
    user_id    BIGINT UNSIGNED NOT NULL COMMENT 'sys_user.id（后台账号）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_node_user (node_id, user_id),
    KEY idx_node (node_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审批节点指定人员';

ALTER TABLE approval_node
    MODIFY COLUMN assignee_role VARCHAR(32) NULL COMMENT '处理角色；指派人员节点为空';

ALTER TABLE appointment_flow
    MODIFY COLUMN assignee_role VARCHAR(32) NULL,
    ADD COLUMN assignee_type TINYINT NOT NULL DEFAULT 2 COMMENT '2角色 1指定人员' AFTER node_name,
    ADD COLUMN assignee_ids VARCHAR(255) NULL COMMENT '人员节点的 sys_user id，逗号分隔' AFTER assignee_role;
