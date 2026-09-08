-- =====================================================================
-- PH1-20 取镜管理增强 + 售后维修 + 退换货 三表增量迁移
-- 来源: docs/PH1-16_取镜管理_售后维修_退换货方案.md
-- 幂等: CREATE TABLE IF NOT EXISTS (MySQL 5.7+, 可重复执行)
-- =====================================================================

-- ⓪ lc_spectacle_order: 新增 arrive_notify_at (到货/逾期通知最后发送时间, 幂等去重)
SET @has_arrive_notify := (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_spectacle_order' AND COLUMN_NAME = 'arrive_notify_at'
);
SET @sql := IF(@has_arrive_notify = 0,
  'ALTER TABLE lc_spectacle_order ADD COLUMN arrive_notify_at DATETIME DEFAULT NULL AFTER picked_up_at',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ① lc_pickup_receipt 取镜电子签收单(与配镜单 1:1, uk_order 幂等)
CREATE TABLE IF NOT EXISTS lc_pickup_receipt (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id          BIGINT NOT NULL COMMENT '配镜单ID',
  store_id          BIGINT NOT NULL,
  signer_name       VARCHAR(50) NOT NULL COMMENT '签收人',
  signer_relation   VARCHAR(20) DEFAULT 'SELF' COMMENT 'SELF本人/FAMILY家属/FRIEND朋友',
  id_card_last4     VARCHAR(4)  DEFAULT NULL COMMENT '证件后4位(代取必填)',
  signature_img     VARCHAR(255) DEFAULT NULL COMMENT '手写签名图片路径(uploads/)',
  photo_img         VARCHAR(255) DEFAULT NULL COMMENT '现场照片路径(可选)',
  verified_by       BIGINT NOT NULL COMMENT '经办店员ID',
  verified_by_name  VARCHAR(50) DEFAULT NULL,
  prescription_check TINYINT DEFAULT 0 COMMENT '验配确认: 0未做/1通过/2调整',
  check_notes       VARCHAR(500) DEFAULT NULL COMMENT '验配备注(佩戴不适等)',
  created_at        DATETIME DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_order (order_id),
  KEY idx_store_time (store_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='取镜电子签收单';

-- ② lc_repair_order 售后维修单
CREATE TABLE IF NOT EXISTS lc_repair_order (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  repair_no     VARCHAR(32) NOT NULL COMMENT '维修单号 R+yyyyMMdd+4位序号',
  store_id      BIGINT NOT NULL,
  order_id      BIGINT DEFAULT NULL COMMENT '原配镜单(无单维修可为空)',
  member_id     BIGINT DEFAULT NULL,
  consumer_name VARCHAR(50) NOT NULL,
  consumer_phone VARCHAR(20) NOT NULL,
  repair_type   VARCHAR(20) NOT NULL COMMENT 'ADJUST调整/CLEAN清洗/SCREW螺丝/LENS_REPLACE换片/FRAME_REPAIR架修/OTHER',
  frame_issue   VARCHAR(500) DEFAULT NULL COMMENT '镜架问题描述',
  lens_issue    VARCHAR(500) DEFAULT NULL COMMENT '镜片问题描述',
  fee           DECIMAL(10,2) DEFAULT 0 COMMENT '维修费用(免费项为0)',
  warranty      TINYINT DEFAULT 0 COMMENT '是否保修期内 0否/1是(保修内强制fee=0)',
  status        VARCHAR(20) DEFAULT 'RECEIVED' COMMENT 'RECEIVED已受理/IN_REPAIR维修中/DONE待取件/PICKED已取件/CANCELLED已取消',
  expected_done DATE DEFAULT NULL COMMENT '预计完成日期',
  finished_at   DATETIME DEFAULT NULL,
  picked_at     DATETIME DEFAULT NULL,
  picked_by     VARCHAR(50) DEFAULT NULL COMMENT '取件人',
  staff_id      BIGINT NOT NULL,
  staff_name    VARCHAR(50) DEFAULT NULL,
  notify_status VARCHAR(20) DEFAULT 'NONE' COMMENT 'NONE/PENDING_CHANNEL/SENT(取件通知)',
  before_img    VARCHAR(255) DEFAULT NULL COMMENT '维修前照片',
  after_img     VARCHAR(255) DEFAULT NULL,
  notes         VARCHAR(500) DEFAULT NULL,
  created_at    DATETIME DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_repair_no (repair_no),
  KEY idx_store_status (store_id, status),
  KEY idx_phone (consumer_phone),
  KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='售后维修单';

-- ③ lc_return_order 退换货单
CREATE TABLE IF NOT EXISTS lc_return_order (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  return_no     VARCHAR(32) NOT NULL COMMENT '退单号 T+yyyyMMdd+4位序号',
  store_id      BIGINT NOT NULL,
  order_id      BIGINT NOT NULL COMMENT '原配镜单',
  member_id     BIGINT DEFAULT NULL,
  return_type   VARCHAR(10) NOT NULL COMMENT 'REFUND仅退款/RETURN退货退款/EXCHANGE换货',
  reason        VARCHAR(20) NOT NULL COMMENT 'QUALITY质量/PRESCRIPTION度数不适/STYLE款式/PRICE差价/OTHER',
  reason_detail VARCHAR(500) DEFAULT NULL,
  refund_amount DECIMAL(10,2) NOT NULL COMMENT '退款金额(≤原单实付)',
  refund_method VARCHAR(20) DEFAULT 'ORIGINAL' COMMENT 'ORIGINAL原路/CASH现金/WALLET会员钱包',
  status        VARCHAR(20) DEFAULT 'PENDING' COMMENT 'PENDING待审核/APPROVED已同意/REJECTED已拒绝/REFUNDED已退款/DONE已完成(换货)/CANCELLED',
  apply_by      BIGINT NOT NULL COMMENT '申请店员',
  apply_by_name VARCHAR(50) DEFAULT NULL,
  audit_by      BIGINT DEFAULT NULL COMMENT '审核人(MANAGER)',
  audit_by_name VARCHAR(50) DEFAULT NULL,
  audit_note    VARCHAR(500) DEFAULT NULL,
  audited_at    DATETIME DEFAULT NULL,
  refunded_at   DATETIME DEFAULT NULL,
  new_order_id  BIGINT DEFAULT NULL COMMENT '换货生成的新单',
  created_at    DATETIME DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_return_no (return_no),
  KEY idx_store_status (store_id, status),
  KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='退换货单';

-- ⑥ 权限模块 key 接入 (pickup/repair/refund) — 为全部门店种默认行 (幂等 INSERT IGNORE)
--    MANAGER 默认全开; STAFF/OPTICIAN: pickup/repair 开, refund 关(审核仅店长)
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'MANAGER', 'pickup', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'MANAGER', 'repair', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'MANAGER', 'refund', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'STAFF', 'pickup', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'STAFF', 'repair', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'STAFF', 'refund', 0, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'OPTICIAN', 'pickup', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'OPTICIAN', 'repair', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'OPTICIAN', 'refund', 0, NOW(), NOW() FROM lc_store s;

-- 注: 新建门店的运行时权限种入需等权限模块接线后由代码补充 (二期/待Hermes)
