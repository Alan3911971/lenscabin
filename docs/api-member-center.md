# API 契约：会员中心八大模块（C 端）

> 模块：mod-site-api | 版本：v1 | 更新：2026-08-17
> 关联任务：MEMBER-CENTER-DB-003 / MEMBER-CENTER-BE-004
> 供 codex-d1 FE-005 前端 + 小程序联调参考。
> 已有模块（地址/订单/资料/收藏/历史）契约见 `docs/api.md` 与既有 controller，本文件仅覆盖 **BE-004 新增 4 模块**：处方 / 积分 / 卡券 / 售后。

## 总览

| 模块 | 端点 | 说明 | 依赖表 |
|---|---|---|---|
| 处方 | `GET /api/v1/prescription/list` + `GET /api/v1/prescription/{id}` | 我的处方列表/详情 | lc_prescription（已有） |
| 积分 | `GET /api/v1/points` + `GET /api/v1/points/log` | 余额 + 流水分页 | lc_store_member.points（已有）+ lc_points_log（DB-003 新增） |
| 卡券 | `GET /api/v1/coupons` | 我的卡券（含券面信息与状态） | lc_coupon_record + lc_coupon（已有） |
| 售后 | `GET /api/v1/aftersale/list` + `POST /api/v1/aftersale/create`（兼容复数 `/api/v1/aftersales/*`，BUG-MC-ROUTE-001） | 我的售后 + 申请（维修/退换） | lc_store_repair + lc_store_refund（已有，refund 补 customer_phone） |

## 1. 处方 Prescription

### GET /api/v1/prescription/list?memberId={id}

```json
{
  "success": true,
  "count": 2,
  "list": [
    {
      "id": 11, "storeId": 4, "memberId": 3, "memberName": "张三", "memberPhone": "13800001234",
      "sphRight": -3.50, "sphLeft": -2.75, "cylRight": -0.75, "cylLeft": -0.50,
      "axisRight": 180, "axisLeft": 175, "pdTotal": 64, "prescType": "SINGLE",
      "status": "ACTIVE", "createdAt": "2026-08-01T10:00:00"
    }
  ]
}
```

### GET /api/v1/prescription/{id}?memberId={id}

- 归属校验：`prescription.memberId != memberId` → `{"success":false,"error":"无权查看该处方"}`
- 字段同列表项（完整视力参数：sph/cyl/axis/pd/ph/add/prism/va 左右眼）

## 2. 积分 Points

### GET /api/v1/points?memberId={id}&storeId={可选}

```json
{ "success": true, "balance": 320, "memberId": 3, "memberName": "张三" }
```

### GET /api/v1/points/log?memberId={id}&page=0&size=20

- `page`/`size` 兜底：page≥0，size∈[1,50]

```json
{
  "success": true,
  "list": [
    { "id": 1, "memberId": 3, "storeId": 4, "changeType": "EARN", "changeAmount": 50,
      "balanceAfter": 320, "bizType": "order", "bizId": 888, "remark": "订单赠送", "createdAt": "..." }
  ],
  "currentPage": 0, "totalPages": 3, "totalCount": 52
}
```

## 3. 卡券 Coupons

### GET /api/v1/coupons?memberId={id}

```json
{
  "success": true,
  "count": 2,
  "list": [
    {
      "recordId": 5, "status": "AVAILABLE", "claimedAt": "...", "usedAmount": null, "usedAt": null,
      "couponId": 1, "title": "满200减30", "couponType": "CASH",
      "discountAmount": 30.00, "thresholdAmount": 200.00, "discountRate": null,
      "startTime": "...", "endTime": "..."
    }
  ]
}
```

- `status`：AVAILABLE / USED / EXPIRED（AVAILABLE 但已过 `endTime` 自动标 EXPIRED）
- 券已删除/下架 → `title` 显示 "(券已下架)"

## 4. 售后 Aftersale

### GET /api/v1/aftersale/list?phone={手机号}&storeId={可选}

按手机号查询（DB-003 后 lc_store_refund 也支持）：

```json
{
  "success": true,
  "count": 2,
  "repairs": [
    { "id": 1, "storeId": 4, "orderId": 888, "repairType": "FRAME_ADJUST", "problemDesc": "镜腿松动",
      "status": "RECEIVED", "solutionDesc": null, "repairCost": 0, "createdAt": "..." }
  ],
  "refunds": [
    { "id": 2, "storeId": 4, "orderId": 889, "refundType": "RETURN", "reason": "尺寸不合适",
      "refundAmount": 399.00, "status": "SUBMITTED", "rejectReason": null, "createdAt": "..." }
  ]
}
```

- repair.status：RECEIVED / PROCESSING / WAITING_PARTS / COMPLETED / PICKED_UP
- refund.status：SUBMITTED / APPROVED / REJECTED / COMPLETED

### POST /api/v1/aftersale/create

```json
{
  "type": "repair",           // repair | refund
  "storeId": 4,
  "orderId": 888,
  "problemDesc": "镜腿松动",   // repair
  "repairType": "FRAME_ADJUST", // repair: FRAME_ADJUST/LENS_REPLACE/NOSE_PAD/SCREW/CLEANING/OTHER
  "reason": "尺寸不合适",       // refund
  "refundType": "RETURN",      // refund: RETURN/EXCHANGE
  "refundAmount": "399.00",    // refund 可选
  "customerName": "张三",
  "customerPhone": "13800001234"
}
```

```json
{ "success": true, "id": 1, "status": "RECEIVED", "message": "维修申请已提交" }
```

- `type`/`customerPhone`/`storeId` 必填，其余可选
- 错误：`{"success":false,"error":"参数错误：..."}`（400）或 `{"success":false,"error":"type 仅支持 repair/refund"}`

## 5. 错误码约定

| 场景 | HTTP | error |
|---|---|---|
| 参数缺失/非法 | 400 | 参数错误：... |
| 资源不存在 | 200 | 处方不存在 / 会员不存在 |
| 越权 | 200 | 无权查看该处方 |
| 售后类型非法 | 400 | type 仅支持 repair/refund |

## 6. DB-003 迁移清单（同步执行）

1. `CREATE TABLE lc_points_log`（积分流水）
2. `ALTER TABLE lc_store_refund ADD customer_name/customer_phone`（C 端按手机号查售后）
3. 迁移脚本：`lenscabin-platform/db/migration_member_center_db_003.sql`（MySQL 5.7+/8.x 兼容）

## 7. 后续扩展点

- 积分：兑换/签到/下单赠送写流水（`PointsLog` + 余额更新原子化，建议事务）
- 卡券：领取（POST /api/v1/coupons/claim）、下单核销
- 售后：进度查询轮询、门店处理回写、消息通知
