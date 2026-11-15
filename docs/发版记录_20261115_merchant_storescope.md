# 发版记录 2026-11-15 11:51 · mod-merchant（PC 门店归属收口）

## 【发版通知】

| 项 | 内容 |
|---|---|
| 站点/服务 | lenscabin-merchant（8090）/ https://lenscabin.com/merchant/ |
| 变更内容 | PC 端门店归属收口：22 个 `storeId` 静默回落调用点改走 `AiAutomationQueryService#resolvePcStore`；4 个特权角色写入口加 `MerchantRoles.STORE_ROLES` 白名单；`MerchantTryonMediaController` 三处写 IDOR 收口；`MerchantExceptionHandler` 增加 ISE→409 中文出口；调度 `completed_at` 去重回写 |
| 影响范围 | 商家后台 8090 全部 AI/平台账号/放行台/试戴屏保相关读写；重启窗口内不可访问（实测 12.3 秒） |
| 备份位置 | `/opt/lenscabin/backup/mod-merchant.jar.bak-PRE-20261115-115145`（sha256 `4f241cb4…f386b9`，97,682,039B，与替换前运行包**字节相同**） |
| 回滚方式 | `cd /opt/lenscabin && cp -a backup/mod-merchant.jar.bak-PRE-20261115-115145 mod-merchant.jar && systemctl restart lenscabin-merchant` |
| 执行人 | workbuddy-agent（AI 执行，用户授权） |
| 批准人 / 批准时间 | 用户本人 / 2026-11-15 11:35（对话原话「部署」） |
| 开始时间 | 2026-11-15 11:51:45（备份）→ 11:53:22（重启） |
| 验证结果 | 见下 |

## 门禁

`CHANGE_TYPE=java APPROVED=1 SERVICE=lenscabin-merchant bash scripts/pre-deploy-verify.sh` → **EXIT=0，8 节全 PASS，WARN×2**

- WARN①：窗口外执行（11-15 周日，`DOW≤5` 判据不含周末）→ 按规矩 248③ 以 `APPROVED=1` 放行，批准人见上。
- WARN②：`mvn test` 退出码 1（65 条存量失败在基线内），棘轮 `SUMMARY tests=523 bad=65 baseline=65 new=0 fixed=0 age=0.00h`。

门禁跑不动的原因已定位并修复：`JAVA_HOME` 未设置导致 mvn 秒退（3e 一直报「报告过期」的真因）；3b 检查器用 find|xargs awk 被系统杀掉 + Python 输出 CRLF 导致 `comm` 全不匹配，两项均已修（见坑 2026-11-15-02）。

## 产物

- 本地：`mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar`，sha256 `ff382083a95af18d58ec3dd32d87c43954d5906fcd730fd6b0295a4318015003`，97,685,831B，mtime 11-13 14:12:09（晚于最新源码 14:09:34）
- 远端 `/tmp/mod-merchant-new.jar` 同 sha；落位后 `/opt/lenscabin/mod-merchant.jar` 同 sha
- 类清单（Python 集合比对，不用 comm）：old=177 / new=178 / **LOST=0** / ADDED=1（`config/MerchantRoles`）

## 验证

1. 启动：`Started MerchantApplication in 12.302 seconds`（11:53:34），`is-active=active`，`NRestarts=0`，失败关键字 0，11:53 后 ERROR 0 条。
2. HTTP：`/merchant/login` 200、`/merchant/` 302（未登录跳登录）、`/merchant/api/release/pending` 401 JSON。
3. 负向（无会话 + 伪造 JSESSIONID）：`/merchant/api/ai/release/decide`、`/merchant/api/platform-accounts/bind` → 401 中文 JSON；`/merchant/tryon-media/delete`、`/merchant/ai/config` → 302。**无 500**。
4. 零写入反证：`lc_release_decision` 今日新增 0 条；`lc_tryon_media` 共 2 行、今日改动 0 行。
5. 单测：新增 `AiAutomationQueryServiceResolvePcStoreTest` 5 例全绿。

## 未做（需真人会话）

带 MANAGER 登录态的 4 处业务抽测（放行台签字、平台账号绑定、公众号配置、试穿屏保增删）未做——仓库内没有可复用测试账号（密码为哈希）。待用户登录后台点击确认或提供测试账号后补做。

## 遗留（已登记在任务板「下轮固定清单」，本轮不做）

mod-admin 两个 role 入口、无 session 回调三处、`MerchantWechatPayController:67` 定价硬编码 1L、视图 409 分流、`MerchantStoreController:173` `flowStoreId` 读 IDOR、App 6 屏真机 MANAGER 验收、第 3 批 App 屏。
