# API 契约：顾客钱包（余额按商家隔离）

> 模块：mod-saas-core（WalletApiController）| 版本：v1.1 | 更新：2026-08-19（BE-002 源码补推 N27 升级）
> 关联：WALLET-DB-001（uk_member_store 复合唯一）/ WALLET-BE-002（后端 API）/ FE-003（前端 codex-d1）/ TEST-004（验收 codex-d2）
> 数据模型：lc_member_wallet（每 会员+商家 一个钱包，`cashBalance` 现金 / `bonusBalance` 消费金 / `frozenBalance` 冻结 / `totalBalance` 合计）；lc_wallet_transaction 流水。

## 核心规则

1. **余额按商家隔离**：同一会员在 A 店充值/消费不影响 B 店；每店独立钱包（uk_member_store）
2. **消费仅限归属商家**：`pay` 按 memberId+storeId 定位本店钱包扣款，无跨店操作
3. **流水按商家过滤**：transactions 只返回该店钱包的流水

## 1. 钱包列表（按商家分组）

**GET** `/api/v1/saas/wallet/list?memberId={id}`

```json
{
  "success": true,
  "count": 2,
  "list": [
    { "id": 1, "memberId": 3, "storeId": 4, "cashBalance": 100.00, "bonusBalance": 50.00,
      "frozenBalance": 0.00, "totalBalance": 150.00, "createdAt": "..." },
    { "id": 2, "memberId": 3, "storeId": 5, "cashBalance": 200.00, "bonusBalance": 0.00,
      "frozenBalance": 0.00, "totalBalance": 200.00, "createdAt": "..." }
  ]
}
```

## 2. 指定商家余额

**GET** `/api/v1/saas/wallet/balance?memberId={id}&storeId={id}`

```json
{ "success": true, "exists": true, "walletId": 1, "memberId": 3, "storeId": 4,
  "cashBalance": 100.00, "bonusBalance": 50.00, "frozenBalance": 0.00, "totalBalance": 150.00 }
```

钱包不存在时（`exists:false`，余额全 0，不自动创建）：

```json
{ "success": true, "exists": false, "memberId": 3, "storeId": 6,
  "cashBalance": 0.00, "bonusBalance": 0.00, "totalBalance": 0.00 }
```

## 3. 指定商家流水（按商家过滤）

**GET** `/api/v1/saas/wallet/transactions?memberId={id}&storeId={id}`

```json
{
  "success": true,
  "count": 2,
  "list": [
    { "id": 11, "walletId": 1, "txType": "RECHARGE", "amount": 100.00, "accountType": "CASH",
      "sourceOrderId": null, "remark": "现金充值", "createdAt": "..." },
    { "id": 12, "walletId": 1, "txType": "CONSUME", "amount": 30.00, "accountType": "BONUS",
      "sourceOrderId": 888, "remark": "消费金抵扣", "createdAt": "..." }
  ]
}
```

## 4. 消费扣款（仅限归属商家）

**POST** `/api/v1/saas/wallet/pay` `Content-Type: application/json`

```json
{ "memberId": 3, "storeId": 4, "amount": 30, "orderId": 888 }
```

成功：

```json
{ "success": true, "message": "扣款成功", "remainingBalance": 120.00 }
```

失败：

```json
{ "success": false, "error": "余额不足" }
{ "success": false, "error": "参数错误：memberId/storeId/amount 必填" }  // 400
{ "success": false, "error": "金额必须大于 0" }  // 400
```

扣款顺序：**先扣消费金（bonusBalance），不足再扣现金（cashBalance）**；余额不足返回 false。

## 5. 错误码约定

| 场景 | HTTP | error |
|---|---|---|
| 参数缺失 | 400 | 参数错误：... |
| 金额 ≤ 0 | 400 | 金额必须大于 0 |
| 余额不足 | 200 | 余额不足 |

## 6. 测试场景（供 TEST-004）

- A 店充值 100 → A 店 balance=100，B 店 balance=0（隔离）
- A 店消费 30 → A 店 70，B 店不受影响
- transactions(memberId, A店) 只含 A 店流水
- pay 到 B 店钱包余额不足时拒绝，不影响 A 店
- 同会员双商家独立钱包（uk_member_store 已校验）
