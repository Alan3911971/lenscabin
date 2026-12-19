-- ============================================================
-- 公众号验证码登录（2026-11-09）
-- 替代短信验证码：登录码由门店自己的服务号推送
-- MySQL 5.7 兼容（无 ADD COLUMN IF NOT EXISTS / REGEXP_REPLACE）
-- ============================================================

-- 1. 手机号 ↔ 门店公众号 openid 绑定表
--    一个门店一个公众号，所以 openid 只在门店内唯一；同一手机号可以绑多个门店
CREATE TABLE IF NOT EXISTS lc_mp_binding (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  store_id    BIGINT       NOT NULL COMMENT '门店ID（对应 lc_store_wechat_config.store_id）',
  openid      VARCHAR(100) NOT NULL COMMENT '该门店公众号下的 openid',
  unionid     VARCHAR(100) DEFAULT NULL COMMENT '开放平台 unionid，有则可用于跨门店识别',
  phone       VARCHAR(20)  NOT NULL COMMENT '绑定的手机号',
  user_id     BIGINT       DEFAULT NULL COMMENT 'lc_user.id',
  subscribed  TINYINT      NOT NULL DEFAULT 1 COMMENT '1=已关注 0=已取关',
  bound_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  unbound_at  DATETIME     DEFAULT NULL,
  last_msg_at DATETIME     DEFAULT NULL COMMENT '最后一次成功推送时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_store_openid (store_id, openid),
  UNIQUE KEY uk_store_phone (store_id, phone),
  KEY idx_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公众号验证码登录：手机号与openid绑定';

-- 2. 登录码 / 待关注票据
--    status: WAIT_SUBSCRIBE（已出二维码，等用户扫码关注）
--            SENT（已推送到公众号，等用户输码）
--            USED / LOCKED（错太多次）/ EXPIRED
CREATE TABLE IF NOT EXISTS lc_mp_login_code (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  store_id   BIGINT      NOT NULL,
  phone      VARCHAR(20) NOT NULL,
  code       VARCHAR(8)  DEFAULT NULL COMMENT '6位验证码，未关注时为空',
  scene      VARCHAR(64) DEFAULT NULL COMMENT '带参二维码 scene_str，扫码后凭此找回手机号',
  status     VARCHAR(20) NOT NULL,
  channel    VARCHAR(20) DEFAULT NULL COMMENT 'TEMPLATE模板消息 / CUSTOM客服消息 / NONE',
  tries      INT         NOT NULL DEFAULT 0 COMMENT '错误次数，超过5次锁死',
  ip         VARCHAR(64) DEFAULT NULL,
  expire_at  DATETIME    NOT NULL,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  used_at    DATETIME    DEFAULT NULL,
  PRIMARY KEY (id),
  KEY idx_store_phone (store_id, phone, id),
  KEY idx_scene (scene),
  KEY idx_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公众号验证码登录：验证码与待关注票据';

-- 3. 公众号配置表补两列：验签 token 与 AESKey
--    注意：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，重复执行会报 1060，忽略即可
ALTER TABLE lc_store_wechat_config
  ADD COLUMN mp_token  VARCHAR(64) NULL COMMENT '公众号后台服务器配置里的 Token，回调验签用',
  ADD COLUMN mp_aes_key VARCHAR(64) NULL COMMENT '安全模式下的 EncodingAESKey，明文模式留空';

-- 4. 模板消息配置示例（写进 lc_store_wechat_config.template_msg_config）
--    先在公众号后台「模板消息 → 从模板库添加」申请一条登录验证码模板，
--    拿到模板ID后按下面 JSON 填（codeKey/timeKey 换成你模板里的字段名）：
--
--    {"loginCode":{"templateId":"xxxxxxxxxxxxxxxx","codeKey":"code","timeKey":"time"}}
--
--    没配模板ID时会自动降级为「客服消息」，但客服消息只能在用户
--    48 小时内跟公众号有过互动时才能送达，属于兜底不是主路径。
