# AI 试戴：模型改 5.5 后戴不上 —— 根因与修复

日期：2026-12-12 21:00–22:15
现象用户原话：「我把模型改成5.5就戴不上了」

## 一、结论先说

模型没错，5.5 完全可用。错的是**候选表里的模型 code 与 key 没配对**：

- 后台供应商配置把 `doubao-seedream-5-pro` 这条改成了 `doubao-seedream-5.5`；
- 候选梯队 rank1 仍写 `code=doubao-seedream-5-pro`；
- 运行时按 code **精确匹配**后台配置取 key（`configuredKey(provider, code)`），匹配不到 → 回落到候选自带的 `keyRef`；
- 而 rank1 的 `keyRef` 指向 `tryon.zy.cand1.key`，那把 key **零授权**（`/v1/models` 返回空列表）；
- 网关返回 `401 Request denied by Key Auth check. Invalid credentials`。

更致命的是：整张候选表实际只有 **1 条**有效候选（其余 `verified=false` 或火山跨家），所以一错就彻底没有兜底。

## 二、三层证据

### 2.1 授权清单（最硬的一层）

`GET https://aigw.telecomjs.com/v1/models`，逐把 key：

| key 位置 | 指纹 | 授权模型数 | 授权模型 |
|---|---|---|---|
| `tryon.zy.cand1.key`（rank1 当时在用） | `sk-33sYhc…` | **0** | — |
| 后台「豆包5.5」条目 | `sk-EYq1Vg…` | 1 | `doubao-seedream-5.5` |
| `tryon.zy.cand3.key` | `sk-4rZ3jh…` | 1 | `doubao-seedream-5-pro` |

`cand2`（`sk-EYq1Vg2Vvq6iALazFF8jA4jgxbmjijZeV`）长度 **36**，比正常 key 多 1 位，是从未被正确保存的坏值 —— 后台那条 5.5 的 key 才是有效值（35 位）。

### 2.2 生产日志

```
2026-12-12T20:52:10  rank=1 provider=zhiyun code=doubao-seedream-5-pro 失败 decision=NEXT 133ms
                     msg=Request denied by Key Auth check. Invalid credentials
```

对照健康的那些天：

```
2026-12-12T17:48:24  rank=1 code=doubao-seedream-5-pro keySource=provider-config 成功 51838ms
```

成功时是 `keySource=provider-config`；失败那次没有 keySource（因为根本没取到 provider 配置，落到了候选 key）。这一行就是判据。

### 2.3 源码机制

`TryonCandidateLadder.configuredKey(providerKey, code)`：按 `code.trim().equalsIgnoreCase(...)` 在 `geo.provider.list` 里找模型条目，找到就返回该条目的 `apiKey`，找不到返回空串。

`HuoshanTryonService.pickLadderKey(configuredKey, candidateKey, vendorDefaultKey)`：三级回落 —— 后台配置 > 候选 keyRef > 供应商默认 key。

`TryonCandidateLadder.parse`：**`enabled && verified` 不同时为真直接丢弃**。这解释了为什么整张表只剩一条能跑。

## 三、修法（只改 DB 配置，无需发版）

`lc_saas_config.tryon.candidates.json`：

```json
{"order":1,"provider":"zhiyun","code":"doubao-seedream-5.5","keyRef":"","enabled":true,"verified":true},
{"order":2,"provider":"zhiyun","code":"doubao-seedream-5-pro","keyRef":"tryon.zy.cand3.key","enabled":true,"verified":true}
```

要点：

1. **rank1 的 `keyRef` 必须留空**。留空即表示「按后台供应商配置取 key」——以后运营在后台改模型，key 自动跟着走，不会再出现 code/key 错配。
2. **必须补 rank2**。原来只有一条有效候选，5.5 一旦超时/欠费就整单失败；rank2 用已验证的 `5-pro + cand3` 做兜底。
3. 其余 8 条（`Doubao-seedream-4.0` / `qwen-image-2.0-pro` / `5.0-lite` / `Wan2.6` / 四条火山）原样保留，它们本就不满足 `enabled && verified` 或属跨家，不参与执行。

配置读取**无缓存**（`SaasConfigService.get` 每次都 `configRepo.findByConfigKey`），改完即刻生效，不需要重启。

备份：`/opt/lenscabin/backups/tryon_candidates_20261212_211227.json`

## 四、验证（不是推断，是真实出图）

### 4.1 直连出图对比（生产形态：双图 base64 + 2048×2048）

| 组合 | 结果 |
|---|---|
| `doubao-seedream-5.5` + 后台 5.5 的 key | **200 出图成功**，结果 5.3MB |
| `doubao-seedream-5-pro` + `cand3` | **200 出图成功**，结果 518KB |

### 4.2 真实业务接口

`POST http://127.0.0.1:8081/api/v1/tryon/studio/generate`（body：真实人脸 base64 + productId=11）

- 21:15 修复后：`success=true`，`resultImage=/uploads/tryon/20261212/38544bbd….png`，日志 `rank=1 code=doubao-seedream-5.5 keySource=provider-config 成功 24583ms`
- 14:12（全量发版后复验）：`success=true`，`rank=1 code=doubao-seedream-5.5 keySource=provider-config 成功 20475ms`

**5.5 比原来 5-pro 更快**：20.5–24.6 秒 vs 43–54 秒。

## 五、遗留

1. `tryon.zy.cand2.key` 仍是 36 位的坏值（当前无候选引用它生效，暂不处理；若将来要用该 key，需先改成后台的 35 位值）。
2. `tryon.zy.cand1.key` 仍是零授权 key（已不参与执行，建议后续清理或替换为有效 key）。
3. 候选表中 `verified=true` 的两条是本次实测过的；其余条目的 `verified=false` 未变，不参与执行。
4. 小程序端 `useFallbackTryon()` 的静默降级仍在（失败会显示原图 + "试戴完成"），需发小程序版本才能改掉。
