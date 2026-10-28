-- 数据面初始化 DDL（PostgreSQL 16 + pgvector）
-- 由 pg 容器 docker-entrypoint-initdb.d 自动执行；也可手动 psql -f
-- 与 docs/agent-platform/01-数据模型与接口契约.md 保持一致

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS vector;

-- 配额桶：单行原子更新；CHECK(balance>=0) 是最后一道物理防线
CREATE TABLE IF NOT EXISTS dp_quota_bucket (
  tenant_code     TEXT     NOT NULL,
  bucket_id       SMALLINT NOT NULL DEFAULT 0,
  ticket_no       TEXT     NOT NULL,
  ticket_rev      BIGINT   NOT NULL,
  balance         BIGINT   NOT NULL,
  reserved        BIGINT   NOT NULL DEFAULT 0,
  total_consumed  BIGINT   NOT NULL DEFAULT 0,
  period_end      TIMESTAMPTZ NOT NULL,
  grace_until     TIMESTAMPTZ NOT NULL,
  version         BIGINT   NOT NULL DEFAULT 0,
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_code, bucket_id),
  CONSTRAINT dp_quota_bucket_balance_check CHECK (balance >= 0),
  CONSTRAINT dp_quota_bucket_reserved_check CHECK (reserved >= 0)
);

-- 账本：append-only；request_id 唯一 = 幂等的物理保证
CREATE TABLE IF NOT EXISTS dp_quota_ledger (
  id            BIGSERIAL PRIMARY KEY,
  tenant_code   TEXT   NOT NULL,
  request_id    TEXT   NOT NULL,
  agent_run_id  TEXT,
  agent_type    TEXT   NOT NULL,
  source        TEXT,
  provider      TEXT   NOT NULL,
  model         TEXT   NOT NULL,
  est_tokens    BIGINT NOT NULL,
  actual_tokens BIGINT,
  state         TEXT   NOT NULL DEFAULT 'RESERVED'
                CHECK (state IN ('RESERVED','SETTLED','FAILED','REJECTED')),
  error_code    TEXT,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  settled_at    TIMESTAMPTZ,
  CONSTRAINT dp_quota_ledger_req_uniq UNIQUE (tenant_code, request_id)
);
CREATE INDEX IF NOT EXISTS ix_ledger_tenant_time ON dp_quota_ledger (tenant_code, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_ledger_pending ON dp_quota_ledger (tenant_code, state) WHERE state <> 'SETTLED';

-- 上行序号
CREATE TABLE IF NOT EXISTS dp_usage_seq (
  tenant_code    TEXT PRIMARY KEY,
  last_seq       BIGINT NOT NULL DEFAULT 0,
  last_packet_no BIGINT NOT NULL DEFAULT 0
);

-- 本地出箱（待上行）
CREATE TABLE IF NOT EXISTS dp_usage_outbox (
  id          BIGSERIAL PRIMARY KEY,
  tenant_code TEXT   NOT NULL,
  packet_no   BIGINT NOT NULL,
  payload     JSONB  NOT NULL,
  signature   TEXT,
  status      TEXT   NOT NULL DEFAULT 'PENDING'
              CHECK (status IN ('PENDING','SENT','ACKED')),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT dp_usage_outbox_uniq UNIQUE (tenant_code, packet_no)
);

-- Agent 定义与执行（必须分表：定义低频写、执行高频写）
CREATE TABLE IF NOT EXISTS dp_agent_def (
  id             BIGSERIAL PRIMARY KEY,
  tenant_code    TEXT NOT NULL,
  code           TEXT NOT NULL,
  version        INTEGER NOT NULL,
  display_name   TEXT NOT NULL,
  model_policy   JSONB NOT NULL,
  tool_allowlist JSONB NOT NULL,
  limits         JSONB NOT NULL DEFAULT '{}'::jsonb,
  status         TEXT NOT NULL DEFAULT 'DRAFT'
                 CHECK (status IN ('DRAFT','ACTIVE','RETIRED')),
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT dp_agent_def_uniq UNIQUE (tenant_code, code, version)
);

CREATE TABLE IF NOT EXISTS dp_agent_run (
  id            TEXT PRIMARY KEY,
  tenant_code   TEXT NOT NULL,
  agent_code    TEXT NOT NULL,
  agent_version INTEGER NOT NULL,
  trigger       TEXT NOT NULL DEFAULT 'API'
                CHECK (trigger IN ('API','SCHEDULE','EVENT','MANUAL')),
  status        TEXT NOT NULL DEFAULT 'RUNNING'
                CHECK (status IN ('RUNNING','SUCCEEDED','FAILED','CANCELLED','AWAITING_HUMAN')),
  steps         INTEGER NOT NULL DEFAULT 0,
  token_total   BIGINT NOT NULL DEFAULT 0,
  error_code    TEXT,
  started_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  ended_at      TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS ix_run_tenant_time ON dp_agent_run (tenant_code, started_at DESC);

CREATE TABLE IF NOT EXISTS dp_agent_step (
  id         BIGSERIAL PRIMARY KEY,
  run_id     TEXT NOT NULL REFERENCES dp_agent_run(id) ON DELETE CASCADE,
  seq        INTEGER NOT NULL,
  kind       TEXT NOT NULL CHECK (kind IN ('MODEL','TOOL','HUMAN')),
  ref        TEXT,
  status     TEXT NOT NULL CHECK (status IN ('OK','ERROR','DENIED','PENDING')),
  latency_ms INTEGER,
  detail     JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT dp_agent_step_uniq UNIQUE (run_id, seq)
);

-- 工具注册与审计
CREATE TABLE IF NOT EXISTS dp_tool_registry (
  id            BIGSERIAL PRIMARY KEY,
  tenant_code   TEXT NOT NULL,
  name          TEXT NOT NULL,
  version       TEXT NOT NULL DEFAULT '1.0.0',
  description   TEXT NOT NULL,
  input_schema  JSONB NOT NULL,
  output_schema JSONB,
  risk_level    TEXT NOT NULL CHECK (risk_level IN ('READ','WRITE','EXEC','EGRESS')),
  cred_ref      TEXT,
  enabled       BOOLEAN NOT NULL DEFAULT true,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT dp_tool_registry_uniq UNIQUE (tenant_code, name, version)
);

CREATE TABLE IF NOT EXISTS dp_tool_invocation (
  id            BIGSERIAL PRIMARY KEY,
  tenant_code   TEXT NOT NULL,
  run_id        TEXT,
  tool_name     TEXT NOT NULL,
  args_digest   TEXT NOT NULL,
  decision      TEXT NOT NULL
                CHECK (decision IN ('ALLOW','DENY','NEED_HUMAN','HUMAN_APPROVED','HUMAN_REJECTED')),
  decided_by    TEXT,
  result_digest TEXT,
  error_code    TEXT,
  latency_ms    INTEGER,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_tool_inv_tenant_time ON dp_tool_invocation (tenant_code, created_at DESC);

-- 本次运行的工具快照（第 3 层授权的载体）
-- 为什么要单独一张表而不是往 dp_agent_run 加列：
--   加列要 ALTER TABLE，而 ensure_schema 只跑 CREATE IF NOT EXISTS，
--   老库不会被补上列，运行时会静默地"没有第 3 层"。新建表则一定会补上。
-- 快照只能在 POST /internal/v1/tool/run 建一次，建完即冻结：
--   提示注入最常见的目标就是"给自己加权限"，没有写入口才防得住。
CREATE TABLE IF NOT EXISTS dp_tool_run_scope (
  id          BIGSERIAL PRIMARY KEY,
  run_id      TEXT NOT NULL,
  tenant_code TEXT NOT NULL,
  tool_name   TEXT NOT NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT dp_tool_run_scope_uniq UNIQUE (run_id, tool_name)
);
CREATE INDEX IF NOT EXISTS ix_run_scope_run ON dp_tool_run_scope (run_id);

-- 人审工单。★ 绑定的是 args_digest（参数摘要），不是工具名 ——
-- 否则批准了"发一条给张三"，Agent 改成"发给全员"再重放，
-- 同一张工单就干了另一件事（规范 03 §5 里最容易漏的一处）。
CREATE TABLE IF NOT EXISTS dp_tool_approval (
  id             TEXT PRIMARY KEY,
  tenant_code    TEXT NOT NULL,
  run_id         TEXT,
  tool_name      TEXT NOT NULL,
  risk_level     TEXT NOT NULL,
  args_digest    TEXT NOT NULL,
  params_summary TEXT NOT NULL,
  status         TEXT NOT NULL DEFAULT 'PENDING'
                 CHECK (status IN ('PENDING','APPROVED','REJECTED','EXPIRED')),
  decided_by     TEXT,
  decided_at     TIMESTAMPTZ,
  expires_at     TIMESTAMPTZ NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_approval_tenant_status ON dp_tool_approval (tenant_code, status);

-- 配置单一真源（UNIQUE 主键 + 版本号单调递增）
CREATE TABLE IF NOT EXISTS dp_config (
  key        TEXT PRIMARY KEY,
  value      JSONB NOT NULL,
  version    BIGINT NOT NULL,
  source     TEXT NOT NULL CHECK (source IN ('TICKET','BUNDLE','LOCAL')),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 审计（票加载/拒收/时钟异常/超额截断）
CREATE TABLE IF NOT EXISTS dp_audit_event (
  id         BIGSERIAL PRIMARY KEY,
  tenant_code TEXT NOT NULL,
  kind       TEXT NOT NULL,
  detail     JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_audit_tenant_time ON dp_audit_event (tenant_code, created_at DESC);
