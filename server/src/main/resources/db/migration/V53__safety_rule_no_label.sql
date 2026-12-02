-- 安全须知：条目编号可自定义（可留空=不显示编号），正文支持手动换行
ALTER TABLE safety_rule
    ADD COLUMN no_label VARCHAR(16) NULL COMMENT '自定义编号；空串=不显示编号；NULL=用默认序号' AFTER sort_no,
    MODIFY COLUMN title TEXT NOT NULL COMMENT '条目内容（支持换行）';
