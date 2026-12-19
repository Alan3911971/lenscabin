
## 坑 #206：智云网关对「模型不存在」和「key 未授权」返回同一个 401——所以「试一下就知道候选能不能用」是错的（2026-11-05 00:05）

- **实测设计**：拿 `geo.provider.list` 里已开通的 `Doubao-seedream-4.5` 的专属 key，
  对平台目录展示名（Wan2.6-Image / Doubao-seedream-4.0 / 5.0-lite / 5.0-pro-0724 /
  qwen-image-edit-plus / qwen-image-edit / qwen-image-2.0-pro / qwen-image-edit-max）各发一次
  `POST https://aigw.telecomjs.com/v1/images/generations`。
- **结果**：8 个候选全部 `HTTP 401 {"error":"Request denied by Key Auth check. Invalid credentials"}`，
  只有 `Doubao-seedream-4.5` 返回 400（尺寸不合法）。看起来"8 个码都不存在"。
- **定性实验把它推翻**：追加 5 组对照，全部返回**同样的 401**：
  | 对照 | 结果 |
  |---|---|
  | 完全编造的模型码 `no-such-model-xyz-0000` + 有效 key | **401 Invalid credentials** |
  | 文本模型 `qwen3.7-flash` 打图像端点（用它自己的 key） | 401 |
  | 文本模型 `qwen3.7-flash` 打图像端点（用 seedream 的 key） | 401 |
  | `Doubao-seedream-4.5` + 空 key | 401 |
  | `Doubao-seedream-4.5` + 正确 key + 2048×2048 | **200（7.9s 出图）** |
  ⇒ 智云聚合网关**不区分「模型不存在」与「key 未授权该模型」**，一律 401。
  它按 model 粒度发 key（`geo.provider.list` 里 7 个模型 7 把 key），未开通的模型无论码对不对都是 401。
- **后果（这条最要紧）**：401 在六类降级矩阵里默认**不计入降级**（`tryon.standby.authFailDegrade=false`，D 口径）。
  如果将来把候选码填错/未开通就进梯队，主块会**持续 401 但永不降级、也不报"配置错误"**，
  表现为「试戴一直失败、日志只有 401」——排查时极易误判成"账号被风控"。
- **判据**：
  1. **不能用 API 探测候选码是否存在**。候选进梯队的前置条件是「在智云控制台开通 + 拿到该模型的 key」，
     这是外部动作，代码无法代劳；未开通即写入梯队的候选一律视为未点亮。
  2. 配置/日志里出现 `Key Auth check` 时，先查「该 key 是否授权了该 model」，不要先查网络与额度。
  3. 若将来启用 `authFailDegrade`，必须同时区分「401=凭证问题」（应告警而非降级）与
     「401=额度/被限」（可降级），否则会把配置事故当成上游故障来回切。
- **附带实测事实（同轮拿到）**：
  * 智云 `Doubao-seedream-4.5` + 正确 key：`2048×2048` → **HTTP 200 / 7.9s**；
    `1024×1024` → **HTTP 400 `image size must be at least 3686400 pixels`**。
    ⇒ 尺寸下限 **3,686,400 像素**，这就是 `tryOnZy`/`tryOnArk` 里硬编码 `2048x2048` 的原因，
    不是随手写的。任何人想"降尺寸省钱"都会直接 400。
  * 备块火山 ARK（`huoshan.ark_model = doubao-seedream-4-0-250828`，`huoshan.ark_api_key` 36 位）：
    `POST https://ark.cn-beijing.volces.com/api/v3/images/generations` 单图 → **HTTP 200 / 16.9s**，
    `usage.generated_images=1, output_tokens=16384`。
    ⇒ **备块凭证是真能出图的**，`volc.tryon.ark.enabled` 打开后不会打到空配置上。
