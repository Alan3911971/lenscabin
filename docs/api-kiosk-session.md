# API 契约：试戴机扫码登录（kiosk session）

> 模块：mod-site-api | 版本：v1 | 更新：2026-08-16
> 供 codex-d1 前端（试戴机）+ 小程序联调参考。

## 1. 流程

```
试戴机                   后端 (mod-site-api)                微信小程序
  │  POST /api/v1/kiosk/session │                              │
  │ ───────────────────────────▶│ 生成 sessionId + 调微信       │
  │ ◀── {sessionId, qrcodeBase64}│ getwxacodeunlimit 小程序码     │
  │  展示二维码(轮询状态)        │                              │ 用户扫码打开确认页
  │  GET /api/v1/kiosk/session/{id} │                           │ POST /{id}/confirm
  │ ◀── {status:CONFIRMED, user} │ ◀───────────────────────────│ (openid/userId/nickname/avatar)
```

## 2. 接口

### 2.1 创建会话 + 小程序码

**POST** `/api/v1/kiosk/session`

**请求体**：

```json
{ "storeId": 1 }
```

**成功响应 200**：

```json
{
  "success": true,
  "sessionId": "3f2a8c1d9e4b5f6a7c8d9e0f1a2b3c4d",
  "qrcodeBase64": "/9j/4AAQSkZJRgABAQAAAQABAAD..." (PNG base64，前端直接用于 <img src="data:image/png;base64,...">)
}
```

**失败响应**：

```json
{ "success": false, "error": "门店未配置微信小程序 appId/secret" }
```

**说明**：
- `sessionId`：32 位 UUID（无横线）
- 微信小程序码：`getwxacodeunlimit`，`scene=kiosk:{sessionId}`，`page=pages/kiosk-confirm/index`（width=430，check_path=false）
- access_token 走门店小程序配置（`StoreWechatConfig.miniAppId/miniAppSecret`），自动缓存刷新
- 无小程序配置 / token 获取失败 → 明确报错

### 2.2 查询会话状态

**GET** `/api/v1/kiosk/session/{sessionId}`

**响应 200**（WAITING）：

```json
{ "success": true, "status": "WAITING" }
```

**响应 200**（CONFIRMED）：

```json
{
  "success": true,
  "status": "CONFIRMED",
  "user": { "nickname": "张三", "avatar": "https://..." }
}
```

**响应 200**（EXPIRED / 不存在）：

```json
{ "success": true, "status": "EXPIRED" }
```

**说明**：状态流转 `WAITING → CONFIRMED → (5分钟) EXPIRED`。试戴机轮询建议 2s 间隔，遇 CONFIRMED 即登录成功。

### 2.3 小程序端确认登录

**POST** `/api/v1/kiosk/session/{sessionId}/confirm`

**请求体**：

```json
{
  "openid": "oXXXX-xxx",
  "userId": 123,
  "nickname": "张三",
  "avatar": "https://wx.qlogo.cn/xxx"
}
```

**成功响应 200**：

```json
{ "success": true, "status": "CONFIRMED" }
```

**失败响应**（会话不存在或已过期）：

```json
{ "success": false, "error": "会话不存在或已过期" }
```

## 3. 字段规则

| 字段 | 必填 | 规则 |
|---|---|---|
| storeId | 是（创建） | 正整数；门店需配置小程序 appId/secret |
| openid | 建议（confirm） | 小程序用户 openid |
| userId | 建议（confirm） | 会员用户 ID（可在确认页先调登录/注册拿到） |
| nickname/avatar | 否（confirm） | 展示用，可为空 |

## 4. 会话生命周期

- 有效期 **5 分钟**，超时自动转 EXPIRED
- 单机内存 Map（`KioskSessionService`，ConcurrentHashMap + 后台定时清理 60s）
- **未引入 Redis**（项目当前无 Redis 依赖）；多实例部署需改造为共享存储（Redis/DB）

## 5. 审计

- `kiosk.session.create`：创建会话成功
- `kiosk.session.confirm`：用户确认登录

## 6. 联调注意

- 小程序码 `check_path=false`：page 未上线也能生成，便于联调
- 小程序确认页路径 `pages/kiosk-confirm/index` 需在小程序端实现；若路径不同，需同步修改后端 `KioskSessionService.confirmPage()`
- 试戴机端无用户态，登录态由 CONFIRMED 后返回的用户信息驱动
