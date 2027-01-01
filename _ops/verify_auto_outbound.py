#!/usr/bin/env python3
"""自动出库真实单据闭环验证（LC-AUTO-OUTBOUND-0101）。

在生产机执行；只读基线 -> App 手动开单（带真实商品 ID）-> 推进 READY -> 发货成功 -> 提货成功，
每一步核对 lc_store_frame_inventory / lc_store_inventory_log / lc_outbound_order，
验证按订单号幂等只出一次库。
"""
import json
import subprocess
import sys
import urllib.request

API = "https://lenscabin.com/merchant/api/app/"
PRODUCT_ID = 15          # 复古圆框229，store 1 库存 10（验证前只读确认）
STORE_ID = 1


def sql(q):
    out = subprocess.check_output(
        ["mysql", "--defaults-file=/root/.my.cnf", "-D", "lenscabin_com", "-N", "-e", q],
        text=True).strip()
    return out


def api(path, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, headers=headers)
    with urllib.request.urlopen(req, timeout=20) as resp:
        return json.loads(resp.read().decode())


def snapshot():
    inv = sql(f"SELECT quantity FROM lc_store_frame_inventory WHERE store_id={STORE_ID} AND frame_id={PRODUCT_ID}")
    oo = sql(f"SELECT COUNT(*) FROM lc_outbound_order WHERE store_id={STORE_ID} AND status='APPROVED'")
    lg = sql(f"SELECT COUNT(*) FROM lc_store_inventory_log WHERE store_id={STORE_ID} AND frame_id={PRODUCT_ID} AND operation_type='OUTBOUND'")
    return int(inv or 0), int(oo or 0), int(lg or 0)


def main():
    tok = api("login", {"username": "li", "password": "123123"}).get("token")
    if not tok:
        print("LOGIN FAIL"); sys.exit(1)

    b_inv, b_oo, b_lg = snapshot()
    print(f"[BASE] stock={b_inv} approved_outbound={b_oo} outbound_log={b_lg}")

    # ① 手动开单：带真实商品 ID=15
    r = api("orders", {
        "consumerName": "自动出库验收",
        "consumerPhone": "13851918986",
        "items": [{"id": PRODUCT_ID, "name": "复古圆框229", "itemType": "FRAME", "qty": 1, "price": 10}],
        "paymentMethod": "CASH",
        "pickupMethod": "STORE_PICKUP"
    }, tok)
    print("[1 手动开单]", json.dumps(r, ensure_ascii=False))
    if not r.get("success"):
        sys.exit(2)
    oid = r["orderId"]
    ono = r["orderNo"]

    s1 = snapshot()
    oo_row = sql(f"SELECT order_no,related_order_no,status,total_qty,remark FROM lc_outbound_order WHERE related_order_no='{ono}'")
    print(f"[1 出库后] stock={s1[0]} approved_outbound={s1[1]} outbound_log={s1[2]} order={oo_row}")
    assert s1[0] == b_inv - 1, "手动开单未自动扣减库存"
    assert s1[1] == b_oo + 1, "手动开单未生成已出库单"
    assert s1[2] == b_lg + 1, "手动开单未写 OUTBOUND 流水"
    assert "APPROVED" in oo_row and ono in oo_row, "出库单关联订单号或状态不对"

    # ② 推进加工 READY -> PENDING_DELIVERY
    r2 = api("processing/assign", {"orderId": oid, "processingStatus": "READY"}, tok)
    print("[2 推进READY]", json.dumps(r2, ensure_ascii=False))

    # ③ 发货成功（应幂等跳过）
    r3 = api("ship", {"orderId": oid, "expressCompany": "顺丰", "expressNo": "SF-AUTO-OUTBOUND-TEST"}, tok)
    print("[3 发货成功]", json.dumps(r3, ensure_ascii=False))
    assert r3.get("success"), "发货失败"
    s3 = snapshot()
    print(f"[3 出库后] stock={s3[0]} approved_outbound={s3[1]} outbound_log={s3[2]}")
    assert s3 == s1, "发货成功重复扣减库存或重复建单"

    # ④ 提货成功（应幂等跳过）
    r4 = api(f"orders/{oid}/complete", {}, tok)
    print("[4 提货成功]", json.dumps(r4, ensure_ascii=False))
    assert r4.get("success"), "提货完成失败"
    s4 = snapshot()
    print(f"[4 出库后] stock={s4[0]} approved_outbound={s4[1]} outbound_log={s4[2]}")
    assert s4 == s1, "提货成功重复扣减库存或重复建单"

    print(f"[PASS] 订单 {ono}（id={oid}）手动开单自动出库一次，发货/提货均幂等跳过；库存 {b_inv}->{s4[0]}")


if __name__ == "__main__":
    main()
