# LensCabin 项目长期记忆（2026-11-17 13:35 更新）


## 分享有礼（2026-11-17，LC-SHARE-INVITE-1117）
- 规则：登录用户分享小程序 → 好友授权登录成功（手机号绑定）→ 分享人自动得 ¥10 无门槛券；同一好友只计一次，上不封顶。
- 后端：表 `lc_share_invite_reward`（inviter_id+invitee_id 唯一键=幂等硬闸门）；`ShareInviteRewardService.reward()` REQUIRES_NEW（失败不影响登录）+ `CouponRepository.incIssued` 原子递增；触发点 `WechatMiniProgramService.tryShareReward`（login/bindPhone 双触发，条件=phone 非空 && invite_by 非空）；接口 `GET /api/v1/share/invite/summary`；券模板 `lc_coupon.coupon_no=SHARE_INVITE_10`。
- 前端：`app.captureInviter`（`?inviter=` 与 `scene=pt:`）+ `app.sharePath()`；`share-cover.applyShare` 统一追加；login 带 `promoterId=pendingInviter`；页面 `pages/share-reward/index`；我的服务「分享有礼」。
- **上线依赖 mp 提审**：旧版不带 inviter/promoterId，未发布前真机授权成功不会发券。
- 坑：2026-11-17-04（wxss 插规则破坏花括号→整包 UPLOAD_FAIL）、2026-11-17-05（真机 UI 残留导致假幂等，判据用 last_visit/日志）。

## ★ 当前状态：11-17 五轮发版完成，主闭环+统计缺陷全部修复，小程序 1.0.100 待提审
- 11-17 五轮发版：jar `778f359f`→`81127bcf`→`00ced964`（merchant 11:38）→ `57b5e579`（merchant 12:31 支付修复）；site-api `e3bee316`（12:23）→ `164ab786`（13:24 统计接口）。静态层 `20261117a`（+page-pipe.js/pay-qr.html）。git `c097ff02`（NAS+GitHub 双推均成功）。
- **★ 支付丢单修复（坑 2026-11-17-02）**：商户号 1440071102 已切微信公钥模式（serial=PUB_KEY_ID_…），/v3/certificates 403 → 回调验签丢单。修复：site-api `WechatPayService` + merchant `MerchantWechatPayService` 双侧「验签不可用→商户私钥查单核实 SUCCESS+金额核对(分)才落库」。实测微信重试回调自动补单。**别再走平台证书路径**；两份 WechatPayService 是拷贝，改一处必须 grep 另一处。
- **部署脚本坑**：`deploy_api.sh` 认 `mod-site-api.jar.new` 会自动 mv；`deploy_merchant.sh` 只备份+重启**不替换 jar**（先 cp 覆盖 mod-merchant.jar 再跑）。token 手拼 ts 用毫秒（SiteTokenService）。
- **★ 小程序统计五缺陷已修（LC-MP-COUNTER-1117，坑 2026-11-17-03）**：优惠券/积分商城/会员中心三页原是**整页 mock**（假券/假积分580/假5280），后端真接口早就有没人调。修复：`GET /member/stats`（token，tryonCount/couponCount/points/totalSpent/钱包）、`/coupons` `/points` token 化、`POST /points/sign`（当日幂等）/`/points/exchange`（adjustPointsGuarded 余额守卫）、`/device/tryon` 带 token 落 customerId、`/device/records` 带 token scope=mine（修隐私）。**TryonRecord 不用加列**（customerId=lc_user.id 语义已对）。小程序 1.0.100 已 UPLOAD_OK，**待用户 mp 后台提审**。上传链路：本机 `tar --transform 's,^,lenscabin-platform/,'` 带上 private key → ssh cat 传 /tmp → `miniapp-ci` 解压跑 server_upload.js（version/desc 在仓库根 server_upload.js）。
- **主闭环已验收（真实数据）**：小程序下单→微信 JSAPI 支付→回调补单 PAID→门店端加工推进（PROCESSING 50%→READY 100%）→取镜签收 COMPLETED→会员端同步 completed/100%。E2E 商品 lc_merchant_product id=16 已下架（OFF_SALE，保留供订单历史）。订单 106 是真实成交记录。
- **接手铁律**：真读项目根五件套（`规矩文档.txt`/`踩坑日志.md`/`共享记忆.md`/`知识图谱.md`/`工作面板.md` 先看第一节）+ `运维接入与发版规范.md`/`运维手册.md`，要 wc -l + sha256sum 比指纹，别只扫标题。
- 真机 UI 自动化：adb 物理分辨率 1440x2560，截图换算比例 x2.368/y2.370（曾犯「预览 x 当物理 x」错误）；微信小程序入口=首页下拉面板→搜索小程序。

## 0. 开工铁律
- **不得编译部署（除非用户明确授权）**；**不整页重写已有页面**，只做增量（保留 DOM/样式/函数名）。流程：静态预览→用户确认→合并→编译→部署。
- 工作记忆（`.workbuddy/memory/`）≠ 共享记忆：事实/教训必须落项目根三件套+工作面板，别的会话才 grep 得到。
- 编译锁 `%TEMP%\lenscabin_build.lock`（用完删）。任务板 `task_board.lenscabin.json`（done + notes；工作面板是脚本生成的，禁止手改）。
- 记账顺序：开发→用户确认→踩坑日志→共享记忆→知识图谱→规矩文档→git→GitHub+NAS 双推→报告。
- 坑号必带体系标识：日期系 `坑 2026-10-22-31`，流水系 `坑 #13`~`#28`（`#27` 故意空缺）。禁简写「坑 26」。

## 1. 产品红线
- 内容分发=纯分发（生产→审核→发布→回流）；**商业化整套不做**（点数/流量包/购买/充值/续费/额度字样禁用）。平台只 6 个：抖/快/小红书/B站/头条号/视频号。官方 OAuth+Agent，不做蚁小二本地客户端与爬虫授权。
- token 商业化（AI 试戴+GEO）照常：复用 `lc_store_quota_model`，`agent_type=GEO`，SaaS 直销；套餐 A/B/C 仅档位标记。扣费必须原子 UPDATE（`balance>=?`，影响 0 行拒绝，不许负余额）。
- GEO 提及率/推荐率标「API 口径采样值」，不承诺必被推荐。

## 2. GEO
- 入口 `/merchant/ai/geo`；`MerchantGeoController`（JdbcTemplate，**不建 JPA 实体**，ddl-auto=update 会反向改表）；视图 `ai/geo-xxx`（prefix 已含 merchant/），片段 `~{ai/geo-frag :: ...}`。11 张 `lc_geo_*` 表。
- 巡检：Java 单线程池串行→Python `geo_probe.py`→原子扣费→回写批次。
- 硬坑：①`lc_geo_inspect_result` 无 deleted 列；②列名 `agent_type` 非驼峰；③`tryon_count` NOT NULL 无默认，INSERT 必给 0；④`ROW_COUNT()` 须与 UPDATE 同连接；⑤`competitor_hits` 依赖 `lc_geo_competitor` 名单；⑥时间字段先 `String.valueOf` 再截位；⑦提及率 0% 是真实结论。
- Key 在 `/opt/lenscabin-ai-publisher/llm_keys.json`（不进 git）。火山用 `ep-xxxx` 接入点。MiniMax 走 `ai.omniroute.*`，model 前缀 `minimax-cn/MiniMax-Text-01`，**通道不可并发（poolSize=1，>15s 504）**，`max_tokens=512`，失败不扣费。

## 3. 架构/运维
- 四服务 systemd（Restart=always）：8081 site-api / 8090 merchant / 8092 tryon / 8089 admin。日志统一 `/opt/lenscabin/logs/lenscabin-<服务>/spring.log`（按天轮转 .gz；merchant 的 `logs/` 层不能漏）。`/opt/lenscabin/logs/merchant.log` 与根目录 `mod-merchant.log` 历史遗留早已停写，别用。历史用文件日志，刚 restart 的原始 stdout 用 `journalctl -u lenscabin-<服务>`（/var/log/journal 不存在）。坑 #146。
- 新域名 SSL 必加 ACME location `location ^~ /.well-known/acme-challenge/ { root /www/wwwroot/<域名>; }`；续签靠 crontab `0 3 * * * certbot-renew.sh`，无 systemd timer。
- **接入**：先 `grep -i '^Host' ~/.ssh/config` 看真源（本机 11-09 实测只有别名 `lenscabin`，同 IP:8036，密钥 `lenscabin_5366_key_recovered`；`ssh tycloud` 可能报无法解析）。SSH 必带 `-o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1`。scp 不可用 → `ssh ... "cat > /tmp/x" < 本地文件`。Windows .sh 传前转 LF。宝塔 5368 本机不通（云安全组拦）。
- MySQL：用户 `lenscabin_com`（非 root），库同名；`mysql --defaults-file=/root/.my.cnf`（口令路径会变）。5.7：无 REGEXP_REPLACE / ADD COLUMN IF NOT EXISTS。
- 部署：`mvn -Pprod -DskipTests -pl mod-merchant -am package` → jar ~97MB 传 `/tmp` → `deploy_merchant.sh`。部署前比对类清单 `unzip -l | awk '{print $4}' | grep '\.class$' | sort` + `comm -13 new old`。**新页面上线必带 session curl 验 HTTP 码**（先 curl -c 登录，否则 302）。
- 改模板以**生产 jar 内版本**为基线（`unzip -p`）；mod-merchant 是 fat jar，会遮蔽 mod-ai-agent 同名模板。本机 JDK 只能用 `D:\devtools\jdk`。浏览器实测用生产内 Playwright（`/root/.cache/ms-playwright/chromium-1223` + `DISPLAY=:55` + `--no-zygote`）。

## 4. 关键表
- 流水线 `lc_ai_content_pipeline`（`lc_content_pipeline` 不存在）。自动化任务+执行历史共用 `lc_agent_task`（定义行 SCHEDULED/PAUSED/RUNNING，执行行 COMPLETED/FAILED 且 title 前缀 `[立即执行]`；SQL 不按门店过滤）。AI 配置 `lc_saas_config`（`ai.api_key`/`ai.api_url`/`ai.omniroute.*`/`ai.video.*`/`ai.brand.*`/`ai.enabled.products`，改前先 SELECT）。发布台账 `lc_ai_publish_task`。

## 5. 发布链路
- `publish_status ∈ PUBLISHED/PARTIAL/FAILED/MANUAL/NO_PLATFORM`；只有真发出去才 PUBLISHED，全失败保持 COMPLETED 便于重发。
- 三类第三方阻塞：抖/快账号掉线 status=2 需重扫码；头条/小红书 403「流量不足」=蚁小二额度耗尽；B站 `Locator.set_input_files: Timeout`。
- 查账号：`HOME=/root YIXIAOER_PROJECT_DIR=/opt/yxer-project/yixiaoer-skill-3.2.20 /usr/local/bin/yxer accounts`（错误在 stderr）。

## 6. UI/交付偏好
- **审美负反馈=做减法**。深色头部图标纯白>描边盒；定宽图标显式 margin-right。
- 小程序昵称三级：后台 name→微信 nickname→`LensCabin会员+尾号`；登录不得用微信昵称覆盖 name。
- 延续会话先 `git log --oneline -8` + `git status` + grep 磁盘，别重做已完成的活。**grep 结果不许 `| head` 截断就下结论**（曾误报「PC 无会员中心页」）。
- **交付不要弹屏/不要自动开预览面板**，只在文字里给路径与结论。
- 小程序上传：本机打 tgz（排除 node_modules，结构 `lenscabin-platform/...`）→ 生产 `server_upload_run.py`（Windows venv 在 `Scripts/`）。UPLOAD_OK ≠ 线上生效，需用户 mp 后台提审。

## 7. 数字员工成本（2026-10-30 首批生产样本 n=2）
- 单 run ¥0.21~0.31（2,084~3,079 token，均值 ¥0.26），1~2 轮 FINAL。静态模型 `_tools/agentcore_cost_model.py` 是上界（高估 7.7×）。成本由固定 prompt 主导（每轮全量重发）。
- **熔断与计费不同源**（`budget.charge(reply.length()/4)`，低估 13.6~80×）——正确性缺陷，优先于降本。`n≥20` 才谈均值/p95。采样 `_tools/run_agent_eval.py <编号>`，凭据走 `LC_EVAL_USER`/`LC_EVAL_PWD`（不入库）。

## 8. 判据速查（别重复踩）
- **钱相关四方对齐**（规矩 239）：`balance` 减少 = `total_consumed` 增量 = 流水 `model_tokens` 增量 = 该笔记账值，同事务窗口取。`updated_at`/守恒式/binlog 语句是伪证据（JPQL 批量 UPDATE 不触发 @PreUpdate）——坑 2026-10-30-12/#133。
- **凭据靠指纹不靠文件名**（规矩 240）：`tycloud-deploy.key`=`jdqfsrQOH4t…pZyl3c`✅ / `fastadmin_deploy_key`=`iF8fSaKp…MkLxX0`❌ / `id_ed25519`=`LJ0h9ZGq…u1/E`❌个人。三把注释都写 root@ecm-171f 但不是同一把。禁显式 `-i`（-i 覆盖 config，坑 #143）。Windows 用 `icacls /inheritance:r /grant:r "$env:USERNAME:F"`。
- **动生产前必过门禁**（规矩 248）：`bash scripts/pre-deploy-verify.sh`，FAIL>0 不许动手；越窗需 `APPROVED=1` + 批准人。一次只做一类变更（§1.2）。
- **窗口≠发版许可**（规矩 292，2026-11-05 用户纠正）：唯一触发=用户正式通知。样本洁净度：est_tokens<256 不可作成本口径（坑 #126）。配置真源三问：哪台机哪个路径/容器实际挂载/有无 tenant+version 区分。

## 视频检测能力（2026-10-31 实测）
- 生产能直接解码 mp4（OpenCV cv2，不必装 ffmpeg），真实路径 `/opt/lenscabin/uploads/ai/videos/<storeId>/<yyyyMMdd>/<md5>.mp4`（带 store 层）。OCR：`tesseract 4.1.1`（chi_sim/chi_tra/eng）、PIL、cv2 齐全；**必须按置信度过滤 raw stdout**（`-l chi_sim --psm 6 tsv`，只留 conf≥60），否则乱码误判。实测现有视频确无烧录字幕（真实结论非检测缺失）。

## 用户明确偏好（2026-11-10 23:37）
- **不再推进/提醒密钥轮换、git 历史擦除、密钥清理复扫**；`LC-SECRETS-1110` 已取消，SEC-1028-001 密钥待办同样不主动推进。安全类发现给一次结论即可，不每回合挂待办催。
