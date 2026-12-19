# GitHub 推送状态与排查结论（2026-12-19 更新）

## ✅ 最终状态：推送成功

- **GitHub 仓库** `Alan3911971/lenscabin` 的 `main` 分支已推送源码快照：
  - 远端 SHA = `3d2f269b9e467a8e81f3d10b56a4b0019c1d0c3f`（已通过 API 核验一致）
  - 推送时间：2026-12-19 09:59:22Z
  - 内容：5167 个源码/文档文件（约 78MB）
- **本地 `main` = NAS `main`** = `4a36d1d2`，1064+ 提交、647MB 完整历史完好无损，工作区干净。
- `origin` = `https://github.com/Alan3911971/lenscabin.git`（原误写为不存在的 `lenscabin-platform`，已修正）。

## 推送方案（最终采用）

GitHub 只存**源码快照**（单个独立提交，无历史），完整历史保留在本地与 NAS：

1. **精简文件**：从 7518 个跟踪文件中排除 1641 个构建产物/缓存
   - 扩展名：apk/jar/mp4/pdf/png/jpg/zip/so/class/war/pyc 等
   - 目录：`_chrome_cdp_*`（浏览器缓存）、`BOOT-INF/lib`、`_jarpart_*`
   - 原始 663MB → 精简 78MB（tar.gz 约 23MB）
2. **排除敏感文件**（GitHub Secret Scanning Push Protection 拦截，共 13 个）：
   - GitHub PAT：`git_push_backup.py`、`git_push_gh_retry.py`、`nas_push_gh.py`
   - 火山引擎 AccessKey/SecretKey：`mod-saas-core/.../VolcSignerV4Test.java`
   - 支付私钥/示例密钥：AlipayService.java、WechatPayService.java、MerchantWechatPayService.java、RefundService.java、WechatTransferService.java、wechat-pay-config-form.html、`private.wx9f54c7127b829f57.key`
   - OpenAI key：`docs/AI试戴_5.5模型配对修复_20261212.md`
3. **构造方式**：用临时 `GIT_INDEX_FILE` + `git update-index --stdin` + `git commit-tree` 构造独立提交，不切分支、不动工作区、不污染主 index。
4. **推送**：守护脚本等代理窗口（github.com 间歇可达），用 classic PAT 经 `http.proxy=127.0.0.1:60591` 推送，一次撞窗成功。

## 排查过程中的关键结论

1. **网络**：本机直连 github.com 不通；代理 `127.0.0.1:60591` 间歇可达（约 20–40% 窗口）。本地转发器 `proxy3.py`（8899→60591，纯 TCP 字节转发）可让内置浏览器访问 GitHub 完成授权/生成 token。
2. **凭据**：OAuth 设备码 token（`ghu_`）无仓库写权限；classic PAT（`ghp_`，repo 权限）有效，身份 `Alan3911971`。
3. **仓库名**：GitHub 真实仓库是 `lenscabin`（描述"LensCabin AI试镜舱系统"），非 `lenscabin-platform`。
4. **传输瓶颈**：647MB 全量对象经不稳代理反复中断；精简到 78MB 后传输成功。
5. **Secret Protection**：GitHub 拒绝含密钥的推送（GH013 / `push declined due to repository rule violations`），排除 13 个敏感文件后通过。

## 安全提醒

- classic PAT `lenscabin-push`（note 名）已设为**永久有效**，明文曾在对话中出现。
  - 若不再需要推送，请到 GitHub Settings → Developer settings → Tokens (classic) 删除。
- 所有含明文 token 的临时脚本已删除；临时凭据文件已清除；后台进程已清理。
- 快照中已排除含真实密钥的文件，但原始完整历史（本地/NAS）仍含这些敏感文件，如对外分发仓库请注意。

## 后续可选

- 如需把完整 1064 提交历史也推到 GitHub，需在网络稳定环境（能直连 github.com）下单独操作。
- 如需更新 GitHub 上的源码，重新构造精简快照提交并推送即可（参考上文构造方式）。
