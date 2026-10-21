# G3 修复实施记录：C 端 token 签名（PC + 微信小程序 + 抖音小程序）

> 2026-10-21 · 状态：**代码已写完，未编译、未部署、未上传**
> 前置：体检报告 G3「site_/demo_ token 无签名可伪造」

## 一、代码改动清单（已完成）

| 文件 | 类型 | 内容 |
|---|---|---|
| `mod-site-api/.../service/SiteTokenService.java` | **新建** | HMAC-SHA256 签发/校验，密钥 DB>配置>进程随机，60s 缓存热更新 |
| `mod-site-api/.../controller/ApiAuthController.java` | 改 | `resolveUserId` 分新旧两路 + `/login`、`/register` 返回 token |
| `mod-site-api/.../controller/ApiWechatController.java` | 改 | `mini-login`、`mini-phone` 返回 token |
| `mod-site-api/.../controller/PhoneAuthController.java` | 改 | 短信登录 + 账号登录（lc_user 分支）返回 token |
| `_migration_site_token_20261021.sql` | 新建 | 密钥/有效期/开关三条配置，幂等写法 |

**未改动**：`resolveUserId` 方法签名保持 `public static`，12 处调用方零改动。

## 二、关键设计决策（含依据）

1. **token 格式 `site_{userId}_{ts}_{sig}`**，sig = HEX(HMAC-SHA256("{userId}.{ts}", secret)) 前 32 位。
   - 注意 `split("_")` 后 `parts[0]` 是 `"site"` 不是空串，userId 在 `parts[1]`（已验证）。
2. **手写 HMAC 不引 jjwt** —— 对齐共享记忆 2026-10-17「别改回 jjwt」+ 店员端 `MerchantAppTokenService` 同款手法。
3. **密钥存 `lc_saas_config`** 而非另起新表 —— `SaasConfigRepository` 现成可用（规矩 51③ 能用现成键/表就别另造）。
4. **兼容期 `site.token.strict=false`** 放行旧 3 段 token，避免后端先上线时打断存量登录（规矩 71 三端同步）。
5. **旧格式告警去重**：按 userId + 5 分钟间隔，防止存量客户端刷爆日志。

## 三、踩到的坑（本次实测发现，写给下次）

### ★ 坑 1：`lc_saas_config.config_key` 没有唯一索引
`SHOW INDEX FROM lc_saas_config` 生产实测**只有 PRIMARY(id)**。这意味着：
- 重复插同名键会产生两行 → JPA `findByConfigKey` 返回 `Optional` 抛 `IncorrectResultSizeDataAccessException` → **登录接口直接 500**
- 所以迁移脚本必须用 `INSERT ... SELECT ... WHERE NOT EXISTS`，不能裸 `INSERT`

### 坑 2：测试脚本自己写错断言，差点误判代码有 bug
我写 `assert parts[0]==''` 认为 `"site_13_..."` 首段是空串，实际是 `"site"`。脚本报错后先核对真实取值才确认代码没问题。
→ 教训：**测试脚本失败时先验证断言本身，别急着改被测代码**。

### 坑 3：`isSignedFormat` 只判段数不够
原写法 `split("_").length == 4` 会把 `site_a_b_c` 这种脏 token 误判成新格式去走验签。
已改为额外校验 `parts[1]`/`parts[2]` 可解析为数字 + `parts[3].length() == 32`。

### 坑 4：密钥缓存导致改配置需重启
初版 `cachedSecret` 一旦赋值永不刷新。已加 60 秒 TTL，改 `lc_saas_config` 后最多 1 分钟自动生效，**不用重启服务**。

## 四、上线步骤（**每一步都要你单独授权**）

### 步骤 0：生成密钥
```bash
python -c "import secrets,base64;print(base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip('='))"
```

### 步骤 1：备份 + 写配置（生产库，需单独授权）
```bash
# 备份
mysqldump -ulenscabin_com -p<pw> --where="config_key LIKE 'site.token.%'" \
  --no-create-info --complete-insert lenscabin_com lc_saas_config \
  > /opt/lenscabin/backup-db/bak_site_token_$(date +%Y%m%d-%H%M%S).sql
# 改脚本里的 __PASTE_SECRET_HERE__ 后执行
mysql -ulenscabin_com -p<pw> lenscabin_com < _migration_site_token_20261021.sql
# 核对：必须恰好 3 行
mysql -ulenscabin_com -p<pw> lenscabin_com -e \
  "SELECT config_key,LEFT(config_value,12) FROM lc_saas_config WHERE config_key LIKE 'site.token.%';"
```

### 步骤 2：编译（需单独授权）
```bash
export JAVA_HOME=D:/devtools/jdk      # ★ 只能用这个，PATH 里的 jdk-17 缺 lib/modules 且假成功
mvn -Pprod -DskipTests -pl mod-site-api -am package
```

### 步骤 3：部署前校验（规矩 45/66/67）
- sha256 本地 vs 生产对账
- 类清单用 **python 集合比对**（不许 `comm`）：`unzip -l | awk '{print $4}' | grep '\.class$' | sort`
- `javap -p` 验 `SiteTokenService` 的 `issue`/`verify` 在字节码里
- ★ **`SiteTokenService` 在 `mod-site-api` 主 jar 内**（不在 mod-saas-core），直接 `unzip -p` 主 jar 即可，无需进 lib

### 步骤 4：部署 + 验证（需单独授权）
四场景必测：
1. 旧 3 段 token 仍可用 → 日志出现 WARN
2. `POST /api/v1/auth/login` 返回体含 `token` 字段
3. 新 token 调 `/auth/me` 正常返回
4. **篡改 userId 的伪 token 返回 401**（负向，规矩 99）

### 步骤 5：PC 站（静态页，改完即时生效）
★ 按规矩 113：**已实测确认线上真身是仓库 `.scripts/login.html`（md5 `a4d999f7...`，15951 字节），
不是根目录 `login.html`（11937 字节，过期副本，改它无效）**。

| 文件 | 线上 md5 | 是否要改 |
|---|---|---|
| `.scripts/login.html:177` | `a4d999f781f169dbe8d3b59efc3182b4` | ✅ **改这个** |
| `login.html:149`（仓库根） | `d86a1a3eacf7eac144102c7dd60ff20e` | ❌ 过期副本，不对外服务 |

- 改 `.scripts/login.html:177`：`var token=data.token||'demo_'+Date.now()` → `var token=data.token;` + 空则报错
- 出静态预览给你看 → 点头后上传 `/www/wwwroot/lenscabin.com/login.html`
- 改完 **再 curl 一次确认线上内容已变**（规矩 104）
- 该文件已被 git 跟踪，正常提交即可

### 步骤 6：小程序（微信 5 处 + 抖音 6 处）
- 改完 `node --check` 全量 + `grep -c` 对数量
- 上传走生产服务器 IPv4 出口（本机 IPv6 会被拒 `-10008`）
- **`UPLOAD_OK` ≠ 线上生效，需你去 mp 后台提审**

### 步骤 7：观察 2 周后切严格
```sql
UPDATE lc_saas_config SET config_value='true', updated_at=NOW()
 WHERE config_key='site.token.strict';
```
切换后 60 秒生效，验证旧 token 被拒、新 token 正常。有问题改回 `false` 即可回滚。

## 五、回滚方案
- 代码：回退 jar（部署脚本自带 `bak-<ts>` 备份）
- 配置：`site.token.strict` 随时切回 `false`，无需回滚代码
- 最坏：删掉 `site.token.*` 三条配置 → 回落到"进程随机密钥 + 放行旧格式"，行为等同修复前

## 六、遗留风险
| 风险 | 处理 |
|---|---|
| 小程序 `sms/login` 原始 `userToken`（UUID）仍无后端校验 | 本次保留不动（避免影响存量前端），后续统一 |
| `demo_` 前缀 token（PC 历史脏数据） | 从来就不被 `resolveUserId` 接受，改 PC login.html 后不再产生 |
| 会员接口用 `openid` 直传（无 token） | 属另一个缺口 G4，本次不动 |
