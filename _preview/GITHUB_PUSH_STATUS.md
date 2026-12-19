# GitHub 推送状态与排查结论（2026-12-19）

## 最终状态
- 本地 `main` = NAS `main` = `a71765bed173557f155333e14c7d46148fcf1840`，工作区干净，1064 个提交，647MB Git 对象。
- GitHub 仓库 `Alan3911971/lenscabin` 仍为空（size 0 KB，pushed_at 2026-08-31）。
- `origin` 已修正为 `https://github.com/Alan3911971/lenscabin.git`（原误写为 `lenscabin-platform`，该仓库不存在）。

## 已排除的问题
1. **网络**：本机直连 github.com 不通；代理 `127.0.0.1:60591` 间歇可达（约 20–40% 窗口），需重试。
   - 本地转发器 `proxy3.py` 已验证可用：`8899 -> 60591`，纯 TCP 字节转发（避免 CONNECT 重复发送 bug）。
2. **凭据**：OAuth 设备码 token（`ghu_`）无仓库写权限（"Resource not accessible by integration"）。
   - 已改用 classic PAT（`ghp_`，勾选 repo），身份 `Alan3911971`，对 `lenscabin` 仓库 `push: true`，凭据有效。
3. **仓库名**：GitHub 上真实仓库是 `lenscabin`（描述"LensCabin AI试镜舱系统"，创建于 2026-08-31），非 `lenscabin-platform`。

## 当前阻塞点
- 仓库对象 647MB（1064 提交），快照本身 663MB / 7517 文件（含 `_jarpart_*`、`BOOT-INF/lib/*.jar`、APK、视频、PDF 等大二进制）。
- 代理对 git 的 CONNECT 长连接不稳定：大数据 pack 传输反复 `curl 55 Send failure` / `sideband packet` / `502` / `Empty reply`。
- API 小数据通道稳定（blob/tree/commit 等小 JSON 请求可达），但逐文件 API 上传 7517 个文件不现实。
- 已尝试创建单提交快照分支（`github-snapshot`，1 提交 / 7517 文件）推送，仍失败；已切回 `main` 并删除临时分支。

## 可选后续方案
1. **网络稳定时重试**：在网络窗口稳定（代理连续多次 200）时执行
   `git -c http.proxy=http://127.0.0.1:60591 push origin main`（需 PAT）。
2. **排除大二进制**：新建快照提交时排除构建产物（APK/JAR/视频/PDF 约 530MB），仅推 133MB 源码，成功率更高。
3. **分块 API 上传**：用 GitHub Git Data API 分批建 blob/tree/commit，绕过 git 协议。
4. **换网络环境**：在能直连 github.com 的网络下直接 push，最省事。

## 安全提醒
- 曾在浏览器中生成 classic PAT `lenscabin-push`（note 名），明文在对话中出现过。
- 请到 GitHub Settings → Developer settings → Personal access tokens → Tokens (classic) 删除 `lenscabin-push`，或确认其 30 天过期策略可接受。
- 所有临时凭据文件已清除（`_gh_token.txt`、`/tmp/gh_pat.txt` 等）。

## 可复用脚本
- `_preview/_gh_watch.sh`：设备码授权轮询（拿 token 写入 `_gh_token.txt`）。
- `_preview/_gh_auto_push.sh`：监听 token 自动推送并清除。
- `_preview/_push_github.sh <PAT>`：一次性 PAT 推送（不落盘）。
