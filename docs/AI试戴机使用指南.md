# AI 试戴机使用指南 (v10.0 - 2026-07-30)

## 一、设备概览

AI 试戴机是顾客线下试戴智能眼镜的硬件设备,通过摄像头拍照 + AI 算法生成试戴效果图。

### 设备 SN 注册

```bash
# 通过门店后台注册
/admin/store/tryon → 试镜舱设备 → 新增
SN: TRYON-2026-001
门店: 选当前门店
型号: HUAWEI MatePad Pro 13.2 (演示机)
```

## 二、试戴数据流

### 设备 → 系统(边界清晰)

设备**只**向系统传递以下数据:
- 顾客基础信息(性别/年龄段,可选手机号)
- 最终确认的眼镜款式(Frame ID)
- 试戴时长/截图

设备**不**传递:
- ❌ 价格核算
- ❌ 开单操作
- ❌ 支付信息
- ❌ 配镜参数

## 三、完整业务流程

```
1. 顾客到店 → AI试戴机拍照
2. 试戴机展示多款眼镜推荐
3. 顾客选定款式 → 试戴机生成试戴图
4. 试戴机传送 {顾客信息 + FrameId} → 系统 lc_tryon_record 表
5. 导购在工作台看到待跟进列表(新试戴记录)
6. 导购选中 → 触发 AiOrderService
7. AI开单助手按标准流程引导(SPH/CYL/AXIS/PD)
8. 参数校验通过 → 生成配镜单
9. 顾客选择是否参与盲盒
10. 盲盒揭晓 → 优惠抵扣
11. 选择支付方式(扫码/会员余额)
12. 支付完成 → 订单同步全系统
13. 业绩归属该导购(开单时间戳)
```

## 四、API 接口

### 试戴机 → 系统

```http
POST /api/v1/tryon-record
Content-Type: application/json

{
  "customerId": 123,
  "storeId": 1,
  "source": "DEVICE",
  "deviceSn": "TRYON-2026-001",
  "frameId": 5,
  "frameName": "经典TR90轻量款",
  "snapshotUrl": "https://lenscabin.com/uploads/tryon/snap_20260730_xxx.jpg",
  "resultImage": "data:image/jpeg;base64,...",
  "faceData": "{"age":25,"gender":"M"}",
  "action": "TRYON",
  "durationSec": 45
}
```

### 响应

```json
{
  "code": 200,
  "data": {
    "id": 456,
    "guideId": 8,
    "message": "试戴记录已同步,导购 8 已收到通知"
  }
}
```

## 五、设备厂商集成

### HUAWEI MatePad Pro 13.2

1. 在设备设置中填入服务器地址:`https://lenscabin.com/api/v1/tryon-record`
2. 填入门店 SN(后台分配的设备号)
3. 启动试戴 APP,设备每完成一次试戴自动上报

### 其他厂商

参考 API 规范,实现 POST /api/v1/tryon-record 即可。

## 六、导购端操作(新)

### 查看试戴列表

```bash
GET /merchant/guide-orders/from-tryon/{tryonRecordId}
```

> 2026-10-18 更正：本指南原写的是 `/admin/store/guide-order/from-tryon/{id}`，
> 但该地址在代码里**从未存在**（`AiOrderService.startFromTryon()` 写好了却没有调用方）。
> 门店店员日常用的是 mod-merchant(:8090)，实际路径已补在上述地址。

导购在工作台看到:
- 试戴记录(顾客信息 + 款式)
- 一键发起开单按钮
- 关联到该导购(guideId)

### 业绩归属

`lc_spectacle_order.guide_id` 字段自动关联试戴时的导购,业绩自动归因。

## 七、状态查询

```http
GET /api/v1/tryon-record?storeId=1&startDate=2026-07-01&endDate=2026-07-30
```

返回该门店在指定时间范围内的所有试戴记录。

## 八、数据统计

| 指标 | 来源 |
|------|------|
| 试戴总人次 | lc_tryon_record COUNT(*) |
| 独立用户数 | COUNT(DISTINCT customer_id) |
| 设备试戴 | WHERE source='DEVICE' |
| 线上试戴 | WHERE source='ONLINE' |
| 转化率 | 转化订单/试戴总人次 |
| 热门确认款式 | GROUP BY frame_id ORDER BY COUNT DESC |

## 九、故障排查

| 现象 | 检查项 |
|------|------|
| 设备上报失败 | 1. 网络是否通 2. SN 是否注册 3. JWT token 是否过期 |
| 试戴记录不显示 | 1. storeId 是否正确 2. 关联导购是否在职 |
| AI 开单无响应 | 1. AiOrderService 是否启动 2. 16 参数校验是否通过 |

v10.0 | 2026-07-30 | 门店后台完整版
