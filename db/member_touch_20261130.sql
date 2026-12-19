-- 会员回访闭环（2026-11-30）
-- 1) 会员表加「最近一次回访联系时间」，标记联系后该日期参与「最近接触」计算，名单自动下沉
ALTER TABLE lc_store_member
  ADD COLUMN last_touch_at DATETIME NULL COMMENT '最近一次回访联系时间';

-- 回滚
-- ALTER TABLE lc_store_member DROP COLUMN last_touch_at;
