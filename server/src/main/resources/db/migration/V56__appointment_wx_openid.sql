-- 2026-12-16：「我的预约」归属修正
-- 以前只靠 visitor.wx_openid 一个字段记归属：同一个身份证从另一个微信提交预约时会被改绑（抢占），
-- 原微信立刻看不到自己的单；新微信反而继承了该访客全部历史预约（例如 12-02 的旧单）。
-- 现在：
--   visitor.wx_openid 只做「档案主微信」——首次绑定后不再被其他微信抢占；
--   appointment.wx_openid 记录这一单是哪个微信提交的；
--   「我的预约」= 自己名下的档案预约 + 自己微信提交的预约。

ALTER TABLE appointment
    ADD COLUMN wx_openid VARCHAR(64) NULL COMMENT '提交预约的微信 openid（我的预约归属，不随访客档案改绑）' AFTER visitor_id;

CREATE INDEX idx_appointment_wx_openid ON appointment (wx_openid);
