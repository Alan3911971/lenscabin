

## 2026-11-04 23:25–11-05 00:10 三连发版：试戴 Governor 上线 + 白名单扩键 + P2 结构化块（用户「继续推进，把没有做完的全部做完」）

### 一、发版（越窗，审批人 Alan，会话内 23:21 明确指示；门禁 8 节全 PASS、窗口项 WARN）

| 序 | 服务 | 包 sha256 | 大小 | 备份 | 启动 | 验证 |
|---|---|---|---|---|---|---|
| 1 | lenscabin-api (8081) | `49acf19f…` | 68,444,121B | `mod-site-api.jar.bak-20261104-232514`(=17f049ef) | 11.457s | ERROR 0、8081 监听、status 接口 403/200/403 三态 |
| 2 | lenscabin-admin (8089) | `ae4c1656…` | 91,859,156B | `mod-admin.jar.bak-20261104-233345`(=e44e01ef) | 13.973s | ERROR 0、线上字节码确认白名单 13 键 |
| 3 | lenscabin-admin (8089) | `c4fc51cd…` | 91,860,636B | `mod-admin.jar.bak-20261104-234404`(=ae4c1656) | 13.467s | 配置页生产渲染 200 + 端到端建档 |

- 发 site-api 前按规矩 204 重取该服务线上 jar 做基线：外层「仅生产有=0」、`ApiExceptionHandler` 取回后等价、
  `mod-common` 317=317、`mod-saas-core` 相对已上线 merchant 只差本次 5 新增 + 4 修改。
- 发 admin 前同样重取基线：外层「仅生产有=1」= `templates/admin/saas-config.html.bak-20261102`
  （**他人手工改生产包内模板留下的备份**，非代码；已提取到 `/opt/lenscabin/backup/` 留档，新包不再含）；
  当前 `saas-config.html` 与本地一致（未进差异清单），故发版不覆盖任何人工改动。

### 二、试戴接线生产验证（P1.2 S-b/S-c）

1. `GET /api/internal/tryon/route/status`：无 token **403**、错 token **403**、正确 token **200**，
   返回 `state=PRIMARY, governanceEnabled=false, faildownThreshold=2, minStandbySeconds=180, probeSuccessStreak=3, standbyAvailable=false`
   ⇒ 新增代码真实加载，默认关闭与改造前等价。
2. 真实试戴一次（`/api/v1/device/tryon`，人脸图 + `frameId=14`）：**HTTP 200 / 18.6s / 出图**，
   四方对齐：`lc_store_quota_tryon.balance 616→615`、`total_consumed 84→85`、流水 285、记录 129。
   `updated_at` 仍停在 2026-10-14 —— 再次印证规矩 239 的「updated_at 是伪证据」。
   测试痕迹已全清（记录/设备/流水/图片删除，余额回补 616/84，回查 count=0）。
3. 为验证 status 接口，已在库中写入 `internal.api.token`（32 位随机，仅 127.0.0.1 可达）。

### 三、P2 完成（配置页主备结构化块 + 白名单建档）

- `ConfigUpsertPolicy.allowedNewKeys()` 只读视图；`SaasConfigController.groupOf()` 抽成可测方法，
  `tryon.*` / `volc.tryon.*` 单独归「试戴主备治理」组；`list()` 把「白名单已登记但库中无行」的键渲染为
  **未初始化草稿行**（`draftKeys`），保存即走 G2 首次建档。
- 模板新增「试戴主备治理」卡（备块门禁 / 降级与回主参数 / 运行时状态说明），`config-row.html` 加「未初始化」徽标。
- 验证三级证据（规矩 289）：离线渲染（15,162 字符，6 断言全 true，草稿键仅渲染一次，密钥原文只在 hidden）
  → 生产渲染 200（66,202 字符，含全部新区块）→ 端到端保存建档（`tryon.standby.block` 从 ABSENT 到
  PRESENT 且 description 来自策略登记，测后删除回查 CLEANED）。
- 单测：`SaasConfigGroupingTest` 2 例 + `ConfigUpsertPolicyTest` 6 例全绿。

### 四、P3 实测结论（外部开通是天花板，不是代码）

- 智云 `Doubao-seedream-4.5` + 正确 key + `2048x2048` → **200 / 7.9s**；`1024x1024` → **400 尺寸不足**。
- 8 个候选（Wan2.6-Image、seedream-4.0、5.0-lite、5.0-pro-0724、qwen-image-edit-plus/edit/2.0-pro/edit-max）
  → **全部 401 `Key Auth check`**；对照实验证明**该网关对「模型不存在」与「未授权」返回同一个 401**。
- 备块火山 ARK `doubao-seedream-4-0-250828` → **200 / 16.9s**，备块凭证真实可用。
- 尺寸下限 **3,686,400 像素**（是代码硬编码 2048×2048 的真实原因，不得下调）。
- 结论：主备两块都真实可用，具备打开 `tryon.standby.enabled` 的技术条件（是否打开属 D17 决策）；
  候选梯队暂无可点亮项，需智云控制台开通并取专属 key（外部动作）。

### 五、仍阻塞（非本会话可解）

| 项 | 阻塞原因 |
|---|---|
| P2 剩余「候选排序启用 / B2 候选梯队键位登记」 | 依赖 ≥2 个可用候选；P3 实测只有 1 个可用，登记 B2 等于给未开通模型开后门 |
| P3 点亮 | 智云控制台开通 + 签发该模型 key（外部授权） |
| NAS 推送 | 本机无 NAS 授权公钥（`git push nas` publickey 拒绝），GitHub 仍不通 |
| 镜框图文件 | `lc_merchant_product.main_image=/uploads/half_mykita.jpg` 有记录但文件不存在，属数据/文件不一致，建议另单排查 |
