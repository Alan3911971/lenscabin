-- 2027-01-01 自动出库按订单号幂等硬闸门（LC-AUTO-OUTBOUND-0101，规矩 293）
-- 背景：发货成功 / 手动开单 / 提货成功三处都触发自动出库，一张配镜单只能出一次库。
-- 生产执行前核实：lc_outbound_order 当前 0 行，related_order_no 无重复；
-- MySQL 唯一索引允许多个 NULL，不影响手动建单（related_order_no=NULL）。
ALTER TABLE lc_outbound_order
  ADD UNIQUE INDEX uk_lc_oo_related_order_no (related_order_no);
