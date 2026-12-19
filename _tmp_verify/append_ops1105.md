

## 十一、试戴主备治理（2026-11-04 上线）运维要点

### 11.1 上线内容与制品

| 服务 | 包 | 作用 |
|---|---|---|
| `lenscabin-site-api` (8081) | `49acf19f…`（68,444,121B，2026-11-04 23:25） | 试戴选路接线：`HuoshanTryonService.tryOn()` 询问 Governor；真实试戴链路在此 |
| `lenscabin-admin` (8089) | `c4fc51cd…`（91,860,636B，2026-11-04 23:44） | 白名单 13 键 + 配置页「试戴主备治理」结构化卡 |

回滚点：`/opt/lenscabin/backup/mod-site-api.jar.bak-20261104-232514`（=17f049ef）、
`mod-admin.jar.bak-20261104-234404`（=ae4c1656）、`mod-admin.jar.bak-20261104-233345`（=e44e01ef）。
`saas-config.html.bak-20261102` 是**他人手工改生产包内模板留下的备份**，已单独提取到 `backup/`，新包不再含。

### 11.2 配置键（全部默认关闭，缺省即“与改造前完全等价”）

| 键 | 默认 | 含义 |
|---|---|---|
| `tryon.standby.enabled` | false | 总开关。false 时每次请求恒走主块，不写状态、不切换 |
| `tryon.standby.block` | volc.tryon.ark | 备块标识 |
| `tryon.standby.forcePrimary` | false | 人工锁主（对欠费不生效） |
| `tryon.standby.faildownThreshold` | 2 | 连续可降级失败达此次数即转备 |
| `tryon.standby.minStandbySeconds` | 180 | **回主**冷却（不约束切备，坑 #203） |
| `tryon.standby.authFailDegrade` | false | 401/403 是否计入降级 |
| `tryon.standby.probeSuccessStreak` | 3 | 自动回切所需连续主成功数 |
| `tryon.standby.autoFailbackEnabled` | false | 自动回切（D4：默认手动为主） |
| `volc.tryon.ark.enabled` | false | 备块可用门禁（还要求 `huoshan.ark_api_key` 非空） |

### 11.3 运行时状态与手动回主

```bash
# 状态（GET）与手动回主（POST），只在 8081 本机可达
TOK=$(mysql --defaults-file=/root/.my.cnf -N -B lenscabin_com -e \
  "select config_value from lc_saas_config where config_key='internal.api.token'")
curl -s -H "X-Internal-Token: $TOK" http://127.0.0.1:8081/api/internal/tryon/route/status
curl -s -X POST -H "X-Internal-Token: $TOK" \
  "http://127.0.0.1:8081/api/internal/tryon/route/recover?operator=ops&reason=manual"
```

- Governor 是 **8081 进程内存态**，重启清零；8089 后台读不到另一进程的计数，故配置页只维护参数、不显示计数。
- `internal.api.token` 为空时该组接口整体 403（默认不可用，不裸奔）。

### 11.4 判据速查（踩过的坑）

- **401 不等于“模型不存在”**：智云聚合网关（`aigw.telecomjs.com`）对「模型码不存在」「key 未授权」「key 为空」
  统一返回 `401 Key Auth check`。排查时先确认该 key 是否授权了该 model，不要先查网络/额度（坑 #206）。
- **图像尺寸下限 3,686,400 像素**：`1024×1024` 会被 400 拒绝，代码里 `2048×2048` 是为满足此约束，**不要下调**。
- **主备两块的实测基线**：智云 `Doubao-seedream-4.5` ≈ 7.9s；火山 ARK `doubao-seedream-4-0-250828` ≈ 16.9s
  （单图）。备块比主块慢约一倍，降级后用户等待时间会明显变长。
- **验证模板类改动必须有渲染证据**（规矩 289）：`_tools/render_check_saas_config.java` 可离线渲染配置页；
  生产侧用「临时 SAAS_ADMIN 账号 → 登录 → GET 配置页 → POST save 测一个白名单键 → 删账号删测试行」。
