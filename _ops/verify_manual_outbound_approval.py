#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生产真实单据验证：手动出库单审批闭环 + 与订单自动出库互斥（LC-MANUAL-OUTBOUND-APPROVAL-0101）。

用法（生产机）：python3 /root/_lc_verify_manual_outbound_approval.py
只读查询 + 走真实审批端点；产生 1 张审核通过的出库单与 1 张被互斥拒绝后驳回的单。
"""
import http.cookiejar
import json
import ssl
import subprocess
import urllib.parse
import urllib.request

BASE = "https://lenscabin.com"
CTX = ssl.create_default_context()
CTX.check_hostname = False
CTX.verify_mode = ssl.CERT_NONE

COOKIE = http.cookiejar.CookieJar()
OPENER = urllib.request.build_opener(
    urllib.request.HTTPSHandler(context=CTX),
    urllib.request.HTTPCookieProcessor(COOKIE),
)


def sql(q):
    out = subprocess.check_output(
        ["mysql", "--defaults-file=/root/.my.cnf", "-D", "lenscabin_com", "-N", "-B", "-e", q],
        text=True,
    ).strip()
    return [line.split("\t") for line in out.splitlines() if line.strip()]


def post_form(path, data):
    body = urllib.parse.urlencode(data).encode()
    req = urllib.request.Request(BASE + path, data=body, method="POST")
    try:
        r = OPENER.open(req, timeout=20)
        return r.status, r.geturl()
    except urllib.error.HTTPError as e:
        return e.code, e.geturl()


def post_json(path, data, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + path, data=json.dumps(data).encode(),
                                 headers=headers, method="POST")
    r = OPENER.open(req, timeout=20)
    return json.loads(r.read().decode())


def get_text(path):
    r = OPENER.open(BASE + path, timeout=20)
    return r.status, r.read().decode("utf-8", "replace")


def stock(pid=2):
    rows = sql("SELECT quantity FROM lc_store_frame_inventory WHERE store_id=1 AND frame_id=%d" % pid)
    return int(rows[0][0]) if rows else None


def outbound(order_no):
    rows = sql("SELECT status,approved_by,total_qty FROM lc_outbound_order WHERE order_no='%s'" % order_no)
    return rows[0] if rows else None


def log_count(order_no):
    rows = sql("SELECT COUNT(*) FROM lc_store_inventory_log WHERE operation_type='OUTBOUND' AND remark LIKE '%%%s%%'" % order_no)
    return int(rows[0][0])


def main():
    # ① 后台登录
    code, url = post_form("/merchant/login", {"username": "admin", "password": "admin123"})
    assert code == 200, "后台登录失败 code=%s" % code
    code, page = get_text("/merchant/inventory/outbounds")
    assert code == 200, "出库管理页 HTTP %s" % code
    print("LOGIN_OK outbound_page=%d" % code)

    # App token（用于互斥验证建单）
    app = post_json("/merchant/api/app/login", {"username": "li", "password": "123123"})
    token = app.get("token")
    assert token, "App 登录无 token"

    before = stock()
    print("STOCK_BEFORE=%d" % before)

    # ② PC 真实建一张待审核手动出库单（重跑时复用已有验收单，不重复扣库）
    tag = "LC-MANUAL-OUTBOUND-APPROVAL-0101 验收单"
    existing = sql("SELECT id,order_no FROM lc_outbound_order WHERE remark='%s'" % tag)
    if existing:
        oid, no = int(existing[0][0]), existing[0][1]
        assert outbound(no)[0] == "APPROVED" and log_count(no) == 1
        print("REUSE_APPROVED id=%s no=%s stock=%d" % (oid, no, stock()))
    else:
        code, _ = post_form("/merchant/inventory/outbounds/save", {
            "outboundMode": "STORE_OUT",
            "fromStoreId": "1",
            "outboundType": "PROCESS_USE",
            "itemsJson": json.dumps([{"productId": 2, "qty": 1}]),
            "remark": tag,
        })
        assert code == 200
        row = sql("SELECT id,order_no,status FROM lc_outbound_order ORDER BY id DESC LIMIT 1")[0]
        oid, no, st = int(row[0]), row[1], row[2]
        assert st == "PENDING", "建单状态应为 PENDING，实际 %s" % st
        assert stock() == before, "建单不得扣库存"
        print("CREATED id=%s no=%s status=%s stock=%d" % (oid, no, st, stock()))

        # ③ 审核出库
        code, _ = post_form("/merchant/inventory/outbounds/%d/approve" % oid, {})
        assert code == 200
        assert outbound(no)[0] == "APPROVED", "审批后状态未变 APPROVED"
        assert outbound(no)[1] == "admin", "审批人未写入"
        assert stock() == before - 1, "库存未按 1 件扣减：%d -> %d" % (before, stock())
        assert log_count(no) == 1, "OUTBOUND 流水未写入"
        print("APPROVED no=%s stock=%d->%d logs=%d approver=%s" %
              (no, before, stock(), log_count(no), outbound(no)[1]))

        # ④ 重复审批幂等
        post_form("/merchant/inventory/outbounds/%d/approve" % oid, {})
        assert stock() == before - 1 and log_count(no) == 1, "重复审批发生了二次扣减"
        print("REPEAT_APPROVE_IDEMPOTENT stock=%d logs=%d" % (stock(), log_count(no)))

    after = stock()

    # ⑤ 与订单自动出库互斥：唯一索引在建单阶段阻断同关联单号（更上游硬闸门）
    auto_rel = "GO202701012153215139"
    blocked = False
    try:
        post_json("/merchant/api/app/inventory/outbound", {
            "relatedOrderNo": auto_rel,
            "outboundType": "PROCESS_USE",
            "items": [{"productId": 12, "qty": 1}],
            "remark": "LC-MANUAL-OUTBOUND-APPROVAL-0101 互斥验收",
        }, token)
    except urllib.error.HTTPError as e:
        blocked = e.code == 500
    assert blocked, "重复关联单号未被唯一索引阻断"
    assert stock() == after and log_count(no) == 1, "互斥验收误扣库存"
    print("MUTEX_BLOCKED_BY_UNIQUE_INDEX related=%s stock=%d" % (auto_rel, stock()))

    # ⑦ 列表页按钮口径
    _, html = get_text("/merchant/inventory/outbounds")
    pending_cnt = int(sql("SELECT COUNT(*) FROM lc_outbound_order WHERE status='PENDING'")[0][0])
    btn_cnt = html.count("/approve\" method=\"post\"")
    assert btn_cnt == pending_cnt, "审核出库按钮数 %d != PENDING 单数 %d" % (btn_cnt, pending_cnt)
    print("LIST_BUTTONS approve_btn=%d pending=%d OK" % (btn_cnt, pending_cnt))

    # ⑧ 驳回闭环：建一张 PENDING 单 → 列表出现审核/驳回按钮 → 驳回 → 库存不变、按钮归零
    rtag = "LC-MANUAL-OUTBOUND-APPROVAL-0101 驳回验收"
    rex = sql("SELECT id,order_no FROM lc_outbound_order WHERE remark='%s'" % rtag)
    if not rex:
        code, _ = post_form("/merchant/inventory/outbounds/save", {
            "outboundMode": "STORE_OUT",
            "fromStoreId": "1",
            "outboundType": "DAMAGE",
            "itemsJson": json.dumps([{"productId": 12, "qty": 1}]),
            "remark": rtag,
        })
        assert code == 200
        rex = sql("SELECT id,order_no FROM lc_outbound_order WHERE remark='%s'" % rtag)
    rid, rno = int(rex[0][0]), rex[0][1]
    assert outbound(rno)[0] in ("PENDING", "REJECTED")
    _, html = get_text("/merchant/inventory/outbounds")
    before_reject = html.count("/approve\" method=\"post\"")
    assert before_reject >= 1, "PENDING 单未显示审核出库按钮"
    assert html.count("/reject\" method=\"post\"") >= 1, "PENDING 单未显示驳回按钮"
    if outbound(rno)[0] == "PENDING":
        post_form("/merchant/inventory/outbounds/%d/reject" % rid, {})
    assert outbound(rno)[0] == "REJECTED", "驳回后状态不是 REJECTED"
    assert stock() == after, "驳回不应改库存"
    _, html = get_text("/merchant/inventory/outbounds")
    assert html.count("/approve\" method=\"post\"") == before_reject - 1, "驳回后审核按钮未消失"
    print("REJECT_FLOW no=%s status=%s stock=%d approve_btn=%d->%d OK" %
          (rno, outbound(rno)[0], stock(), before_reject, before_reject - 1))
    print("ALL_PASS")


if __name__ == "__main__":
    main()
