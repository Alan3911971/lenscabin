# 规矩文档补充：AI 内容生产与平台发布体系（2026-09-18）

> 本文件是《规矩文档.txt》的 AI 体系补充（原文件为 GBK 编码，追加会破坏，故独立成文）。
> 换电脑/新 AI 接手时：规矩文档.txt + 本文档 + AI交接手册.md 一起读。

## 一、平台账号绑定（扫码授权）
1. 绑定一律走**扫码授权**（scan_bind.py Playwright + Java API），不得让用户填账号密码。
2. 绑定后保持登录态（`lc_platform_account.last_active_at`，**7 天保鲜**）；发布前先 `GET /merchant/api/platform-accounts/available` 检测，未绑定/过期平台自动跳过，**不得硬发**。
3. 平台编码固定：DOUYIN=抖音 / KUAISHOU=快手 / XIAOHONGSHU=小红书 / BILIBILI=哔哩哔哩 / TOUTIAO=头条号 / CHANNELS=视频号。
4. 用户扫码成功但未绑定 → 检查 bind-scan 是否被登录拦截器拦（必须放行）。

## 二、视频生成（Seedance）
1. **模型必须是 `doubao-seedance-2-0-260128`（或 2.0/2.5 系列）**；1.0 pro 不支持音频会生成无声视频，**禁止改回**。
2. 改模型前先 `GET /api/v3/models` 确认账号可用 ID（**必须带版本后缀**，否则 404），再更新 `lc_saas_config ai.video.model`。
3. 视频生成后**必须验证音轨**（下载检查 mp4a 计数 ≥1）再交付。
4. 配置权威：`lc_saas_config`（ai.video.model / ai.video.api_key / ai.video.api_url）。

## 三、AI 文本生成（OmniRoute）
1. 统一走 OmniRoute high-availability（lingdie.com:20128）。
2. 调用失败先**测网关健康**（curl 直测 chat/completions）；网关不稳定（返回空）时**等待恢复后重跑任务**，不要反复重试烧额度。
3. 出现「AI模型返回为空」且 3 次重试均失败 → 查 spring.log 区分网关问题 vs 代码问题。

## 四、流水线任务
1. 任务失败先查原因（网关/代码），修复后重新创建或重跑，不静默跳过。
2. 详情页 UI 规范：**左侧竖排步骤导航 + 右侧内容面板**（一步一屏），禁止所有步骤内容纵向堆叠。
3. 两种模式：分步审核（每步人工审）/ 最后审核（全自动 5 步最后统一审）。

## 五、远端命令与构建纪律（强化）
1. **禁 PowerShell 内联复杂引号 / heredoc**；一律本地写文件 → scp → 远端执行。
2. mvn 构建改动 mod-common 必须带 `-am`（否则 NoClassDefFoundError）；验证 jar 内容用 python zipfile（本机 jar.exe 可能报 boot class path 错）。
3. 部署闭环 = 备份旧 jar → `mv jar.new jar` → `pkill -f 'mod-merchant.jar'` 全杀 → 启动 → `curl` 验证 → `grep Started`，**缺一不可**（忘记 mv 会启动旧版）。

## 六、文档闭环（延续工作铁律）
每次 AI 模块开发/修复后：采坑日志 → shared-memory.json → docs/知识图谱.md → 本文档 → git 双备份（NAS + GitHub）→ 报告用户。
