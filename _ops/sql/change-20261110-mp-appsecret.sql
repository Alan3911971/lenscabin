-- ============================================================================
-- 变更：门店1 公众号（试镜舱 wx05a588674344ed25）AppSecret 更新
-- 触发：用户 2026-11-10 22:44 告知「AppSecret 我改过了，更新下」（公众平台重置）
-- 影响面：2 行配置值，无表结构变更
--   · lc_store_wechat_config.mp_app_secret  —— 权威表。MerchantWxMpService / WxMpLoginService /
--     WechatApiClient / AdminWechatController / ChannelProbe / SegmentAudienceTool 全部读这一列
--   · lc_store_config(config_key='mp_app_secret') —— 旧双写镜像，由
--     MerchantStoreConfigController.saveWechat() 同步落，保持两处一致以免日后误读旧值
-- 密钥不入仓：本文件只含占位，执行前用 SET @mp_secret := '…' 从标准输入注入（规范 §7.2）
-- ============================================================================
-- 前置事实（2026-11-10 22:45-22:48 实测，非推断）：
--   1) 库中旧值 8fbca9…55ae 已失效：stable_token 返回 40125 invalid appsecret
--   2) 新值换 stable_token 成功：access_token 137 位、expires_in 7200 ⇒ 是有效凭证
--   3) 未触发 40164 ⇒ 生产出口 IP 已在公众号 IP 白名单内，无需改动
--   4) mp_token（npKJERF7…）验签走 SHA-1(token,timestamp,nonce)，与 AppSecret 无关，本次不受影响
--   5) 读取方均每次查库取配置，无配置级缓存；只有 access_token 有内存缓存（按门店，2 小时）
-- ============================================================================

-- 未注入 @mp_secret 时两个 UPDATE 都不命中（长度 32 当闸门），不会把占位符写进库
UPDATE lc_store_wechat_config
   SET mp_app_secret = @mp_secret, updated_at = NOW()
 WHERE store_id = 1
   AND mp_app_id = 'wx05a588674344ed25'
   AND @mp_secret IS NOT NULL
   AND CHAR_LENGTH(@mp_secret) = 32;

UPDATE lc_store_config
   SET config_value = @mp_secret
 WHERE store_id = 1
   AND config_key = 'mp_app_secret'
   AND @mp_secret IS NOT NULL
   AND CHAR_LENGTH(@mp_secret) = 32;

-- 核对：两处应同步、长度 32、前 8 位相同
SELECT 'lc_store_wechat_config' AS src, LEFT(mp_app_secret, 8) AS head, CHAR_LENGTH(mp_app_secret) AS len
  FROM lc_store_wechat_config WHERE store_id = 1
UNION ALL
SELECT 'lc_store_config', LEFT(config_value, 8), CHAR_LENGTH(config_value)
  FROM lc_store_config WHERE store_id = 1 AND config_key = 'mp_app_secret';
