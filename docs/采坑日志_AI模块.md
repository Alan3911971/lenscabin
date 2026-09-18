# 采坑日志（AI 模块专项，2026-09-18）

> 本文件记录商家后台 AI 体系（工作台/流水线/平台绑定/视频/发布）开发中的全部踩坑。
> 主采坑日志见项目根目录 采坑日志.txt（P1-P44 为历史坑）。

---

## P45【Thymeleaf 视图名双前缀】生产 500 错误
- **现象**：新 controller return "merchant/platform-accounts" 报 500。
- **根因**：生产 yml 已设 `thymeleaf.prefix: classpath:/templates/merchant/`，return 写 "merchant/xxx" 会变成 templates/merchant/merchant/xxx → 找不到视图。
- **修复**：controller return 只写 "platform-accounts"；本地测试环境未设 prefix 需保留完整路径（本地/生产要区分！）。
- **代码位置**：MerchantPlatformAccountController、MerchantWxBindController。

## P46【二维码图片被登录拦截器 302】
- **现象**：页面 img 加载 /merchant/ai-files/qr/scan_视频号.png 被跳登录页。
- **根因**：登录拦截器拦截所有 /merchant/**（除白名单）。
- **修复**：MerchantWebConfig 放行 `/merchant/ai-files/**` + `addResourceHandlers` 映射 `file:/opt/lenscabin/uploads/ai/`。
- **代码位置**：MerchantWebConfig.java。

## P47【整页截图二维码太小扫不出】
- **现象**：扫码提示二维码失效/扫不出。
- **根因**：整页 1555x1242 截图里二维码区域只有几百像素，压缩后模糊。
- **修复**：scan_bind.py 按平台区域裁剪（PLATFORM_CROP 千分比，视频号 0.60,0.35,0.94,0.72）放大 2 倍输出。
- **教训**：给用户扫的二维码必须裁剪放大，不能整页截图。

## P48【bind-scan 被登录拦截器拦 → 扫码成功但未绑定】
- **现象**：手机提示授权成功，但页面显示未绑定。
- **根因**：Python 回调 Java `POST /merchant/api/platform-accounts/bind-scan` 被登录拦截器 302（无 session）。
- **修复**：excludePathPatterns 放行 `/merchant/api/platform-accounts/bind-scan`。
- **代码位置**：MerchantWebConfig.java。

## P49【视频号扫码报错 10052 二维码过期】
- **现象**：扫码提示错误码 10052（二维码过期）。
- **根因**：视频号登录二维码有时效，长时间未扫过期。
- **修复**：scan_bind.py 每 10 秒刷新二维码截图 + refresh_expired_qr 点击刷新失效码，轮询 300 秒。
- **代码位置**：scan_bind.py。

## P50【视频无声：Seedance 1.0 pro 不支持音频】
- **现象**：生成的视频没有声音（用户反馈）。
- **根因**：VideoGenerationService 提交 generate_audio=true，但模型 doubao-seedance-1-0-pro-250528 **不支持音频**（官方：仅 Seedance 2.0/1.5 Pro 支持）。
- **排查**：下载视频本地 Python 检查 → `mp4a` count=0（无音频轨）、`avc1`=2（有视频轨）。
- **修复**：查 /api/v3/models 确认账号可用模型 → 更新 lc_saas_config `ai.video.model = doubao-seedance-2-0-260128` → 实测含 mp4a=1 音轨。
- **教训**：模型能力（是否支持音频）要先查文档/实测，不能只看参数是否传了。
- **代码位置**：VideoGenerationService.java、lc_saas_config。

## P51【模型 ID 必须带版本号后缀，否则 404】
- **现象**：猜测 doubao-seedance-2-0-250528 等提交 → 404 InvalidEndpointOrModel.NotFound。
- **根因**：方舟模型 ID 带版本后缀（2-0-260128），不带/猜错版本即不存在。
- **修复**：用 `GET /api/v3/models` 列出账号真实可用模型 ID（含 seedance 视频模型过滤）。
- **教训**：模型 ID 以 /api/v3/models 返回为准，不猜。

## P52【PowerShell + ssh 内联引号必炸】
- **现象**：`ssh root@host "python3 -c '...'"` 内嵌双引号/f-string/mysql 双引号 → 1064 SQL 语法错 / 转义错。
- **根因**：PowerShell 转义 + 远端 shell 解析层层叠加。
- **修复**：**一律本地写 Python/Shell 文件 → scp 到 /tmp → 远端执行**。
- **代码位置**：所有部署/查库脚本（publisher/ 目录、服务器 /tmp/）。

## P53【mvn 构建不带 -am 导致 NoClassDefFoundError】
- **现象**：部署后启动失败：`NoClassDefFoundError: com/lenscabin/common/repository/StoreStaffWxBindingRepository`。
- **根因**：`mvn -pl mod-merchant package`（不带 -am）用本地 ~/.m2 旧 mod-common，新加的 Repository 类不在。
- **修复**：`mvn clean package -pl mod-merchant -am -DskipTests`（连带依赖模块重编）；**PowerShell 管道会吞构建输出，用 cmd 重定向日志文件**。
- **教训**：改 mod-common 代码后必须 -am 构建；验证 jar 用 python zipfile 读嵌套 BOOT-INF/lib/mod-common jar，jar.exe 本机可能报 boot class path 错。

## P54【部署脚本忘记 mv jar.new】
- **现象**：scp 上传 mod-merchant.jar.new 后重启，启动的还是旧 jar（缺类）。
- **根因**：restart 脚本只有 pkill+nohup，没有 `mv mod-merchant.jar.new mod-merchant.jar`。
- **修复**：deploy 脚本必须含：备份旧 jar → mv 新 jar → pkill → 启动 → 验证 curl + grep Started。

## P55【多进程抢占端口导致部署失败】
- **现象**：多次重启后 8090 被多个实例抢占，新 jar 启动失败（端口占用）。
- **修复**：部署前 `pkill -f 'mod-merchant.jar'`（全杀）→ sleep 3 → 启动 → 验证。

## P56【OmniRoute 网关不稳定 → 流水线任务失败】
- **现象**：流水线任务失败，日志「AI模型返回为空，请稍后重试」3 次重试均失败。
- **根因**：OmniRoute 网关（lingdie.com:20128）曾"搞坏恢复中"，high-availability 路由返回空。
- **修复**：网关恢复后正常；重试失败任务即可。判断方法：curl 直测 OmniRoute 一次看是否返回内容。
- **教训**：AI 调用失败先测网关健康，再排查代码。

## P57【浏览器 bu 会话与用户浏览器登录态分离】
- **现象**：bu.navigate 到商家后台跳登录页（bu 会话无 session），用户浏览器已登录。
- **修复**：bu.resync() 回到用户可见 tab（保留用户登录态），再操作；用户登录/跳页后需 resync。

---

## 通用纪律（本模块总结）

1. **一切远端命令**：本地写文件 → scp → 远端执行（禁内联复杂引号）。
2. **构建**：改动 mod-common 必须 `-am`；构建验证用日志文件 + python zipfile。
3. **部署**：备份 → 替换 → 全杀进程 → 启动 → curl 验证 → grep Started。
4. **AI 配置**：lc_saas_config 是唯一权威（ai.video.model / ai.omniroute.*）；模型能力以 API 实测为准。
5. **登录态**：平台账号 7 天保鲜，发布前先 available 检测；心跳由发布执行器维护。
