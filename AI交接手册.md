# LensCabin 项目 AI 交接手册（换电脑必读）

> 版本：2026-09-18 | 用途：换电脑 / 新 AI 接手时，按本手册即可恢复全部工作上下文与工具能力。
> 配套文档：规矩文档.txt（工作铁律）、采坑日志.txt（踩坑记录）、shared-memory.json（共享记忆）、docs/知识图谱.md（架构图谱）、MULTI_AI_COLLABORATION.md（多AI协作）。

---

## 一、项目是什么

LensCabin 是眼镜行业全链路新零售 SaaS 平台（总部 + 门店二级架构）。

| 层级 | 应用 | 端口 | 入口 |
|------|------|------|------|
| 消费者 C 端 | mod-site-frontend | 8080 | https://lenscabin.com/ |
| C 端 API | mod-site-api | 8081 | https://lenscabin.com/api/ |
| SaaS 后台 | mod-admin | 8089 | https://saas.lenscabin.com/admin/ |
| 商家+门店后台 | mod-merchant | 8090 | https://sj.lenscabin.com/merchant/ |

技术栈：Java 17 + Spring Boot + JPA + Thymeleaf；MySQL 8.0（lc_ 表 70+）；前端 Thymeleaf + Bootstrap 5.3.3 + Chart.js + Font Awesome；微信小程序（原生 WXML）。

Maven 模块：mod-common（实体+Repo）、mod-saas-core（Service）、mod-site-api（REST）、mod-site-frontend、mod-admin、mod-merchant、mod-data-init。

**当前工作区绝对路径（Windows 本机）**：`D:\workspace-java\lenscabin-platform`
**网络路径**：`\\192.168.31.206\workspace-java\lenscabin-platform\`（或 `\\DESKTOP-GGR22BK\...`）
**服务器代码**：`/opt/lenscabin/`（jar + config）与 `/www/wwwroot/lenscabin.com/`（C端静态 html）

---

## 二、生产服务器对接（SSH）

- **服务器**：121.229.160.2，端口 **5366**，用户 **root**
- **密钥**：`C:\Users\Administrator\.ssh\lenscabin_5366_key`（paramiko 用 key_filename 直连，免密）
- **部署目录**：`/opt/lenscabin/`（jar + `config/application-prod.yml`）
- **C 端静态**：`/www/wwwroot/lenscabin.com/`（*.html、/uploads/、/js/、/models/）
- **日志**：`/opt/lenscabin/logs/api.log`（site-api）；`/opt/lenscabin/logs/` 下各模块日志
- **生产 MySQL**：`mysql -ulenscabin_com -p3jDKD2z5Y8j6yEcS lenscabin_com`（本地 3306）

### paramiko 直连模板（部署/查库通用）
```python
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i,o,e = ssh.exec_command('mysql -ulenscabin_com -p3jDKD2z5Y8j6yEcS lenscabin_com -e "SELECT ..."')
print(o.read().decode('utf-8','replace'))
```
> ⚠️ 项目根目录已有大量 `check_*.py / deploy_*.py / verify_*.py / patch_*.py` 脚本，直接复用，别重写。`deploy_site_api_orderfix.py` 是最新的 site-api 部署脚本（杀旧进程→等端口→启动→查日志）。

### 部署 site-api 流程（2026-09-18 现行）
1. 取编译锁（见第五节）
2. Maven 编译（见第四节）
3. 跑 `python deploy_site_api_orderfix.py`（自动备份 jar、杀旧进程、确认 8081 释放、启动、查日志）
4. 验证 `ss -tlnp | grep 8081` + 接口实测 + `grep 'Started SiteApiApplication|FAILED' logs/api.log`

---

## 三、小程序开发环境

- **项目**：`D:\workspace-java\lenscabin-platform\lenscabin-miniapp\`
  - `app.js` 中 `apiBase = 'https://lenscabin.com/api/v1'`；`app.json` 已设 `urlCheck:false`
  - 页面：index（首页）、products（商品列表）、detail（详情）、tryon（AI试戴）、login（登录）、address（地址）、member（我的）、order（订单）、cart（购物车）等
- **AppID**：`wx9f54c7127b829f57`（LensCabin试镜舱）
- **AppSecret**：`f6ddb887d9f14cb3113d5225bcee60c8`（已写入生产 `lc_store_wechat_config` store_id=1）
- **微信开发者工具 CLI**（上传/预览唯一通道）：
  ```
  & "D:\Program Files (x86)\Tencent\微信web开发者工具\cli.bat" upload --project "D:\workspace-java\lenscabin-platform\lenscabin-miniapp" -v 1.0.XX -d "版本说明"
  & "D:\Program Files (x86)\Tencent\微信web开发者工具\cli.bat" preview --project "..." --qr-output "D:\workspace-java\lenscabin-platform\preview_qr_1.0.XX.png"
  ```
- **⚠️ CLI 踩坑**：cli.bat 进程退出码固定为 1（PowerShell 里显示"failed"）是**假错误**；判定成功看 stdout 是否含 `√ upload` / `√ preview` + 包体积表格。
- **⚠️ 用户看不到更新**：上传体验版后用户端需重进小程序/删旧版；开发者工具里需 Ctrl+B 重新编译。生成预览码给用户扫码最直接。
- **版本历史**：1.0.37（轮播图修复）→ 1.0.38（风格分类装修）→ 1.0.39（登录跳转独立页）→ 1.0.40（登录美化+手机号授权）→ 1.0.41（下单失败修复）→ 1.0.42~1.0.56（首页/商品列表按钮图标化迭代，最终 1.0.56 定稿：三按钮统一深色方块+白色线性图标）。
- **预览码历史**：`preview_qr_1.0.37/38/39/40/42/51.png`（在项目根目录）。

---

## 四、Maven 编译

- **本机 Maven**：`C:\tools\apache-maven-3.9.5\bin\mvn.cmd`
- **site-api 单模块**：`& C:\tools\apache-maven-3.9.5\bin\mvn.cmd -P prod clean package -DskipTests -pl mod-site-api -am`（在 D:\workspace-java\lenscabin-platform 下）
- **整项目**（商家后台等必须整编）：`mvn -P prod "-Dmaven.test.skip=true" clean package`
- 编译成功标准：日志含 `BUILD SUCCESS`。
- 产物：`mod-site-api/target/mod-site-api.jar` → 上传 /opt/lenscabin/（scp 优先，大文件勿用 paramiko SFTP）。

---

## 五、多 AI 协作规矩（强制）

1. **编译锁**：`%TEMP%\lenscabin_build.lock`，首行是 owner。取锁=写 `mainagent`+时间；释放=owner 是自己时删文件。**编译前必查，别人锁着就等**。
   - Windows 下规则文件：`build_lock.bat acquire/release/check '名称'`（脚本在项目根）。
2. **任务板**：`task_board.json` / `task_board.md` —— 开工前查有没有人在做同任务，做完更新状态。
3. **上传锁**：上传部署前先查 `task_board.json` 的 deploy_status，报任务→部署→解除。
4. **git 双备份每次必做**：NAS + GitHub（见第六节）。
5. 详见 `MULTI_AI_COLLABORATION.md`。

---

## 六、git 双备份（GitHub + NAS）——每次任务必做

### remote 配置（本地已配好）
```
origin  →  https://github.com/Alan3911971/lenscabin-platform.git   （GitHub，443 端口近期不通）
nas     →  ssh://alan@192.168.31.228/volume1/homes/alan/lenscabin-platform.git   （NAS 群晖，裸仓库）
```

### NAS 推送（可靠，必成）
```powershell
$env:GIT_SSH_COMMAND='ssh -i C:\Users\Administrator\.ssh\id_ed25519_lenscabin -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null'
git push nas main
```
- NAS SSH：192.168.31.228，账号 alan（密码 Su001912，但本机已配 ed25519 免密）
- 仓库路径：/volume1/homes/alan/lenscabin-platform.git（裸仓库，禁止 checkout）
- 本机密钥：`C:\Users\Administrator\.ssh\id_ed25519_lenscabin`

### GitHub 推送（443 不通时欠账，通了再补）
```powershell
git push https://Alan3911971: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@github.com/Alan3911971/lenscabin-platform.git main
```
- **Token**：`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`（用户提供，长期有效；禁止明文写进文档/配置文件——本手册仅限内部交接）
- **GitHub 443 持续不通**：历史上多笔 commit 欠账（912102f/dadd0f9/3231a23/5467f75/ec2888f/2283e4a/c1671ba/e2d5730/266061c/a3d64e7/ee875f4/fd8af7d/8b996f5/8c7493d/b045c4d/13872db/d377634 及之后），NAS 已兜底，网络通了再 `git push origin main` 补账。

### 推送后验证
`git ls-remote nas main` 与 `git rev-parse HEAD` 一致才算成功。
辅助脚本：`git_push_backup.py` / `git_push_gh_retry.py` / `git_push_gh_ssh.py` / `nas_push_gh.py` / `nas_check.py`。

### 当前 git 状态
- 分支 main；HEAD 跟随最近一次提交（交接时 `git log --oneline -15` 查看最新链）。
- 本会话成果链（示例）：...5467f75（地址合并）→ ec2888f（图标👓）→ 2283e4a（🎥）→ c1671ba（矢量PNG）→ e2d5730（深色统一）→ 266061c（恢复emoji）→ a3d64e7（试戴图标+文字）→ ee875f4（纯黑图标）→ fd8af7d（黑边+文字）→ 8b996f5（去文字）→ 8c7493d（参考图抠图标+商品列表页同步）→ b045c4d（去边框放大）→ 13872db（80rpx）→ d377634（三按钮统一设计定稿）。

---

## 七、关键业务事实（2026-09-18 现状）

### 微信支付（真实，非模拟）
- 商户号：**1440071102**；公众号 AppID：wx05a588674344ed25；AppSecret：2be90047bfbc6c393464191c8f52117a
- 支付回调已真实接通；门店余额 = 试戴/充值额度，充值走真实微信支付。
- 历史坑：二维码过期提示、订单号不一致、三表合并（purchase/order 统一）、禁止模拟支付。

### AI 试戴（火山引擎 ARK）
- 火山账号：1338811348；生产已配 AK/SK/API Key（AK=AKLTMGFlYjlkM2YwY2Q5NGMyMWEwYWRmZmEwZWNhODhlNjQ 等，存 lc_volc_account 表）
- **模型强约束**：未经用户同意禁止改模型！当前生产模型 doubao-seedream-5-0-260128 与历史 4-0 不符，谁改的未核实（交接后找用户确认）。
- 试戴链路：前端拍照 → POST /api/v1/tryon/studio/* → 后端调 ARK（商品主图以 base64 传）→ 返回结果图。
- 门店有试戴余额（lc_store_quota 之类），余额不足提示"服务账户余额不足"。

### 用户/地址/订单
- 用户表统一 lc_user（role 区分 CUSTOMER/ADMIN/...）
- 手机号绑定自动合并历史地址（WechatMiniProgramService.bindPhone + AddressRepository.findByPhone）
- 用户34：openid=ou2pr3WMXl6CMiQIWv3vxBMLtRbk，phone=13851918986，site_id=1；地址 id=3（Alan/13851918986/丹阳市娱乐网）

### C 端页面文件（lenscabin.com 静态）
- 首页 index.html、商品列表 products.html、详情 product.html、试戴 tryon.html、会员 member.html、订单 orders.html、结算 checkout.html、登录 login.html（均在 /www/wwwroot/lenscabin.com/）

---

## 八、全部工作文档更新清单（本次交接已做）

1. **规矩文档.txt** → 已追加《工具使用与交接规范》（第九节）
2. **采坑日志.txt** → 已追加 P39+ 近期踩坑（cli 退出码、用户看不到更新、图标反复、部署打架等）
3. **shared-memory.json** → 已追加 `handover_20260918` 段
4. **docs/知识图谱.md** → 已追加 2026-09-18 当前完成状态段
5. **AI交接手册.md**（本文档）→ 工具路径/GitHub/NAS/环境/事实全量备份

---

## 九、换电脑恢复步骤（新机器操作顺序）

1. 安装：JDK17、Maven（C:\tools\apache-maven-3.9.5）、微信开发者工具（默认路径）、Python3（paramiko/PIL）、Git
2. 拉代码：从 NAS `git clone ssh://alan@192.168.31.228/volume1/homes/alan/lenscabin-platform.git`（用 id_ed25519_lenscabin 密钥）
3. 读文档：先读本手册 → 规矩文档.txt → 采坑日志.txt → shared-memory.json → docs/知识图谱.md
4. 配置 SSH 密钥：lenscabin_5366_key（生产）、id_ed25519_lenscabin（NAS）放 C:\Users\Administrator\.ssh\
5. 校验连接：`ssh -i ... 121.229.160.2 -p 5366` 与 `git ls-remote nas main`
6. 微信开发者工具导入 lenscabin-miniapp 项目，AppID 填 wx9f54c7127b829f57
7. 开工：查编译锁/任务板 → 开发 → 测试给用户看 → 四文档更新 → git 双备份 → 报告

---
*本手册由 mainagent 于 2026-09-18 编制，供换电脑/新 AI 无缝接手。*
