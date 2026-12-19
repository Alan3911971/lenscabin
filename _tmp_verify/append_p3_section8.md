
---

## 8. 2026-11-04 23:50 实测回填（真实请求，非推测；坑 #206 / 规矩 290）

> 执行位置：生产机 root（8089/8081 同机），走公网直连，未改任何配置、未改代码。
> 凭证来源：`lc_saas_config.geo.provider.list`（智云聚合，7 个模型各一把 key）与 `huoshan.ark_*`。
> 密钥值全程未打印、未落盘、未入库；下表只记结论。

### 8.1 端点与鉴权口径（已实测确认）

| 项 | 结论 |
|---|---|
| 端点 | `https://aigw.telecomjs.com/v1/images/generations`（与代码 `ZY_API_URL` 一致） |
| 鉴权粒度 | **按 model 发 key**：`geo.provider.list` 内每个模型带独立 `apiKey`；聚合总账号 `apiKey` 字段为空 |
| 未授权返回 | **HTTP 401 `Request denied by Key Auth check. Invalid credentials`** |
| 重要 | 该网关对**「模型码不存在」与「key 未授权该模型」返回同一个 401**（用编造码 `no-such-model-xyz-0000` 对照验证，结果相同）⇒ **无法用探测区分，候选必须先开通** |
| 尺寸下限 | **≥ 3,686,400 像素**；`1024×1024` 直接 `400 image size must be at least 3686400 pixels`。代码硬编码 `2048x2048`（=4,194,304）即为满足此约束，**不可下调** |

### 8.2 图像候选实测结果（I1–I9）

| # | 平台展示名 | 实测 model code | HTTP | 结论 |
|---|---|---|---|---|
| I1 | Wan2.6-Image | 按展示名原样试探 | 401 | **未点亮**：key 未授权（需智云控制台开通该模型并取 key） |
| I2 | Doubao-seedream-4.0 | 按展示名原样试探 | 401 | 未点亮（同上；备块另有 `doubao-seedream-4-0-250828` 走 ARK 直连，已可用，见 §8.3） |
| I3 | Doubao-seedream-4.5 | `Doubao-seedream-4.5` | **200 / 7.9s** | **可用（现状主块即此模型）**；需 `size=2048x2048` |
| I4 | Doubao-seedream-5.0-lite | 按展示名原样试探 | 401 | 未点亮（未授权） |
| I5 | doubao-seedream-5.0-pro-0724 | 按展示名原样试探 | 401 | 未点亮（未授权） |
| I6 | qwen-image-edit-plus | 按展示名原样试探 | 401 | 未点亮（未授权） |
| I7 | qwen-image-edit | 按展示名原样试探 | 401 | 未点亮（未授权） |
| I8 | qwen-image-2.0-pro | 按展示名原样试探 | 401 | 未点亮（未授权） |
| I9 | qwen-image-edit-max | 按展示名原样试探 | 401 | 未点亮（未授权） |

**关于 401 的解释边界**：401 只能证明「这把 key 没有该 model 的权限」，**不能证明该 model code 写错**。
上表 8 个「未点亮」项的正确动作是**去智云控制台确认模型是否上架、开通并取专属 key**，
而不是继续改 code 试错（改码试错在本网关下永远只能得到 401）。

### 8.3 备块（火山 ARK）实测——已可出图

| 项 | 值 |
|---|---|
| 端点 | `https://ark.cn-beijing.volces.com/api/v3/images/generations` |
| 模型 | `huoshan.ark_model` = `doubao-seedream-4-0-250828` |
| 鉴权 | `huoshan.ark_api_key`（36 位，独立于智云） |
| 实测 | 人脸单图 + `size=2048x2048` → **HTTP 200 / 16.9s**，返回 TOS 签名 URL；`usage.generated_images=1, output_tokens=16384` |
| 结论 | **备块凭证真实可用**，`volc.tryon.ark.enabled=true` 打开后不会打到空配置；双图参考未单独测（镜框图文件 `/uploads/half_mykita.jpg` 在库中有记录但文件已不在，属另一处数据/文件不一致，建议另单排查） |

### 8.4 由此确定的三条可执行口径

1. **P3 的天花板是外部开通，不是代码**。候选梯队代码（S2 rank 序列）可以写，但梯队里能填的只有 I3；
   其余 8 个在开通前填进去 = 生产持续 401 且默认不降级（见坑 #206 后果段）。
2. **主备两块目前都真实可用**（智云 7.9s / 火山 16.9s），具备开启 `tryon.standby.enabled` 的**技术**条件；
   是否开启属 D17 灰度决策，不由本次实测替代。
3. **尺寸不可下调**（≥3,686,400 像素）已写入规矩 290，防止后人"降尺寸省钱"造成全量 400。
