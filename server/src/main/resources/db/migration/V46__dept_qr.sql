-- =====================================================================
-- 整改第 11 项：部门二维码（替代原 6 张角色二维码）
--
-- 规则（甲方 2026-12-01 确认）：
--   1. 每个部门一张码，员工扫码绑定后以「该部门审批身份」处理审批；
--   2. 不设有效期，后台可「解除身份」或「重新生成二维码」，重置后旧码立即失效（L3）；
--   3. 一人可绑多个部门，审批时按申请单所属部门自动确定身份，不需要手动切换（L4/L7）；
--   4. 绑定时填写本人姓名，审批单「分管处领导」处显示该姓名（L9）。
-- =====================================================================

CREATE TABLE dept_qr (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    dept_id    BIGINT UNSIGNED NOT NULL COMMENT '部门 id',
    token      CHAR(32) NOT NULL COMMENT '二维码里的绑定令牌（重新生成即失效旧码）',
    status     TINYINT NOT NULL DEFAULT 1 COMMENT '1启用 0已作废',
    created_by BIGINT UNSIGNED NULL COMMENT '生成人（sys_user.id）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_dept (dept_id),
    UNIQUE KEY uk_token (token)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='部门二维码';

-- 微信账号 ↔ 部门：一个微信可绑多个部门，审批时按申请单所属部门确定身份
CREATE TABLE wx_binding_dept (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    binding_id BIGINT UNSIGNED NOT NULL COMMENT 'wx_binding.id',
    dept_id    BIGINT UNSIGNED NOT NULL,
    dept_name  VARCHAR(64) NOT NULL COMMENT '绑定时部门名快照，部门改名不影响历史审批',
    bind_name  VARCHAR(64) NULL COMMENT '扫码人填写的本人姓名（审批单显示用，L9）',
    source_qr  BIGINT UNSIGNED NULL COMMENT '扫码来源 dept_qr.id',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_binding_dept (binding_id, dept_id),
    KEY idx_dept (dept_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='微信账号已绑定的部门身份';
