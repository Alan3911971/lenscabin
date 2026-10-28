-- =====================================================================
-- Agent 平台 · 控制面收包端（用量包上行）—— mod-admin 侧
-- 规范：docs/agent-platform/01-数据模型与接口契约.md 第 5.3 节
-- 参考（验证用）实现：_agent_platform_p0/verify/cp_reference_receiver.py
--
-- 目标库：主站 MySQL（lenscabin_com）
-- MySQL 5.7：无 CHECK 约束、无 REGEXP_REPLACE —— DDL 不使用这些特性
--
-- 语义（收包端三条铁律，与数据面 syncer 严格对应）：
--   201 APPLIED          首次且 packet_no 连续
--   200 ALREADY_APPLIED  幂等重放（payload_sha256 必须一致，否则 409 串包/篡改）
--   409 SEQ_GAP          断号 —— 停在这等补包，绝不跳过（跳过 = 永久丢账）
-- =====================================================================

-- 租户白名单：收包端只认这里登记过的租户。
-- 认证模型：接口无 session，认证 = Ed25519 验签 + 本表白名单（双条件缺一不可）。
CREATE TABLE IF NOT EXISTS ap_tenant (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  code       VARCHAR(64) NOT NULL COMMENT '租户代码 = 数据面 platform.yaml 的 tenant',
  note       VARCHAR(255) NULL COMMENT '备注（哪个客户/哪套数据面）',
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ap_tenant_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Agent平台·控制面租户白名单';

-- 收包台账：每包一行，UNIQUE(tenant_code, packet_no) 在物理层拦截重复计入。
-- 与参考实现同构，另加 refunded/rejected 两列（payload.totals 里有这两个量，
-- 不落库对账就会对不上 —— 参考实现只做了最小集）。
CREATE TABLE IF NOT EXISTS ap_usage_packet (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  tenant_code    VARCHAR(64)  NOT NULL,
  packet_no      BIGINT       NOT NULL COMMENT '包号，租户内从 1 起连续递增',
  from_seq       BIGINT       NOT NULL DEFAULT 0 COMMENT '账本行游标起（dp_quota_ledger.id）',
  to_seq         BIGINT       NOT NULL DEFAULT 0 COMMENT '账本行游标止',
  payload        LONGTEXT     NOT NULL COMMENT '原始包体 JSON（脱敏聚合，无 prompt/客户数据）',
  payload_sha256 CHAR(64)     NOT NULL COMMENT '控制面重算的摘要，幂等与篡改判定都靠它',
  signature      TEXT         NULL COMMENT '数据面 Ed25519 签名（b64url）',
  kid            VARCHAR(64)  NULL COMMENT '验签公钥标识',
  status         VARCHAR(16)  NOT NULL DEFAULT 'RECEIVED' COMMENT 'APPLIED / RECEIVED / REJECTED',
  reject_reason  VARCHAR(255) NULL,
  received_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  applied_at     DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ap_packet (tenant_code, packet_no),
  KEY idx_ap_packet_tenant_time (tenant_code, received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Agent平台·用量包收包台账';

-- 月度汇总：对账/结算直接读这张表，不扫包体。
CREATE TABLE IF NOT EXISTS ap_usage_rollup (
  tenant_code     VARCHAR(64) NOT NULL,
  period          CHAR(10)    NOT NULL COMMENT '归账月，格式 YYYY-MM-01',
  model_tokens    BIGINT      NOT NULL DEFAULT 0 COMMENT '实际消耗 token（SETTLED 行 actual 之和）',
  call_count      BIGINT      NOT NULL DEFAULT 0,
  failed_count    BIGINT      NOT NULL DEFAULT 0,
  refunded_tokens BIGINT      NOT NULL DEFAULT 0 COMMENT '失败退还 token（FAILED 行 est 之和）',
  rejected_count  BIGINT      NOT NULL DEFAULT 0,
  last_packet_no  BIGINT      NOT NULL DEFAULT 0,
  updated_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (tenant_code, period)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Agent平台·用量月度汇总';

-- ------------------------------------------------------------------
-- 上线时手工执行（示例）：
--   INSERT INTO ap_tenant (code, note) VALUES ('lenscabin', 'LensCabin 自有数据面（本地部署首套）');
-- 注意：code 必须与数据面 platform.yaml 的 tenant / 环境变量 AP_TENANT 完全一致，
--       deploy.sh 已有两者核对防线（坑 #74），此处再核一次。
-- ------------------------------------------------------------------
