# -*- coding: utf-8 -*-
"""本地静态预览：验证 s-revcust / s-recdetail 两屏的布局与三态（不连生产、不部署）

做法：
  1. 本地 http server 指向 _app_v2/split/（壳需要同源加载 app-core.js / page-*.js）
  2. init script 写 localStorage.lc_app_token，跳过登录守卫
  3. page.route 拦截 /merchant/api/app/customers*，回构造的样例响应
     （结构严格照 MerchantAppCustomerController 的真实返回，字段名一个不改）
  4. 手机视口 390x844 截图 4 张：列表态 / 明细态 / 凭证(订单) / 凭证(退款)

为什么必须拦接口而不只截静态页：这两屏的内容 100% 由 JS 渲染，
不灌数据截出来就是一张空壳，等于没验证。
"""
import json
import pathlib
import threading
import functools
import http.server
import socketserver

from playwright.sync_api import sync_playwright

ROOT = pathlib.Path(__file__).resolve().parent.parent
SPLIT = ROOT / "_app_v2" / "split"
OUT = ROOT / "_shots"
OUT.mkdir(exist_ok=True)

PORT = 8791


def serve():
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(SPLIT))
    with socketserver.TCPServer(("127.0.0.1", PORT), handler) as httpd:
        httpd.serve_forever()


threading.Thread(target=serve, daemon=True).start()

# ---------- 样例数据（数值取自生产实测形态，不是编的漂亮数） ----------
LIST = {
    "success": True,
    "summary": {"customers": 4, "orders": 35, "amount": 9509.11,
                "refundCount": 4, "refund": 1034.00, "net": 8475.11},
    "total": 4, "page": 1, "size": 20,
    "list": [
        {"cid": "13851918986", "name": "Alan&苏", "phone": "138****8986", "orders": 28,
         "amount": 9509.03, "refundCount": 1, "refund": 300.00, "net": 9209.03,
         "lastAt": "2026-11-02 20:05:00.0", "memberLevel": "GOLD"},
        {"cid": "13800138001", "name": "张三", "phone": "138****8001", "orders": 2,
         "amount": 784.00, "refundCount": 0, "refund": 0, "net": 784.00,
         "lastAt": "2026-10-28 11:20:00.0", "memberLevel": None},
        {"cid": "13200132010", "name": "吴十一", "phone": "132****2010", "orders": 1,
         "amount": 656.00, "refundCount": 0, "refund": 0, "net": 656.00,
         "lastAt": "2026-09-15 15:46:00.0", "memberLevel": None},
        {"cid": "NOPHONE", "name": None, "phone": None, "orders": 4,
         "amount": 1.15, "refundCount": 3, "refund": 734.00, "net": -732.85,
         "lastAt": "2026-08-01 09:00:00.0", "memberLevel": None},
    ],
}

DETAIL = {
    "success": True,
    "head": {"cid": "13851918986", "name": "Alan&苏", "phone": "138****8986",
             "orders": 28, "amount": 9509.03, "refundCount": 1, "refund": 300.00,
             "net": 9209.03, "firstAt": "2026-03-02 10:00:00.0",
             "lastAt": "2026-11-02 20:05:00.0", "memberLevel": "GOLD"},
    "byPay": {"WECHAT": {"count": 18, "amount": 6820.03},
              "ALIPAY": {"count": 6, "amount": 2100.00},
              "CASH": {"count": 3, "amount": 480.00},
              "CARD": {"count": 1, "amount": 109.00}},
    "list": [
        {"kind": "ORDER", "id": 88, "orderNo": "LC17894583288671005", "amount": 386.00,
         "status": "PAID", "platform": "WECHAT", "at": "2026-11-02 20:05:00.0",
         "item": "精工 H 钛架 · 蔡司 1.60 防蓝光", "staff": "刘敏"},
        {"kind": "ORDER", "id": 87, "orderNo": "LC17894580748941004", "amount": 2680.00,
         "status": "COMPLETED", "platform": "ALIPAY", "at": "2026-10-28 14:18:00.0",
         "item": "陌森 3021 · 依视路 1.67", "staff": "王强"},
        {"kind": "REFUND", "id": 16, "orderNo": "LC17891018281151001", "amount": 300.00,
         "status": "SUBMITTED", "platform": "WECHAT", "at": "2026-10-20 09:31:00.0",
         "item": "退货退款 · 常规售后", "staff": None},
        {"kind": "ORDER", "id": 86, "orderNo": "LC17889399990001001", "amount": 50.00,
         "status": "SHIPPED", "platform": "CASH", "at": "2026-09-03 10:01:00.0",
         "item": None, "staff": "刘敏"},
    ],
}

RECEIPT_ORDER = {
    "success": True, "kind": "ORDER",
    "head": {"orderNo": "LC17894583288671005", "amount": 386.00, "status": "PAID",
             "at": "2026-11-02 20:05:00.0", "customer": "Alan&苏", "phone": "138****8986",
             "platform": "WECHAT", "staff": "刘敏", "channel": None},
    "items": [
        {"label": "镜架", "name": "精工 H 钛架", "price": 168.00},
        {"label": "镜片", "name": "蔡司 1.60 防蓝光", "price": 198.00},
        {"label": "加工费", "name": None, "price": 20.00},
    ],
    "discount": 0, "total": 386.00, "cid": "13851918986",
}

RECEIPT_REFUND = {
    "success": True, "kind": "REFUND",
    "head": {"orderNo": "LC17891018281151001", "amount": 300.00, "status": "SUBMITTED",
             "at": "2026-10-20 09:31:00.0", "customer": "Alan&苏", "phone": "138****8986",
             "platform": "WECHAT", "staff": None, "reason": "镜架褪色，要求退货",
             "refundType": "RETURN", "afterSaleType": "常规售后",
             "orderAmount": 516.00, "orderPay": "WECHAT", "orderStaff": "刘强"},
    "cid": "13851918986",
}


def route(r, url, body):
    if "/customers/detail" in url:
        r.fulfill(status=200, content_type="application/json", body=json.dumps(DETAIL, ensure_ascii=False))
    elif "/customers/receipt" in url:
        b = RECEIPT_REFUND if "kind=REFUND" in url else RECEIPT_ORDER
        r.fulfill(status=200, content_type="application/json", body=json.dumps(b, ensure_ascii=False))
    elif "/customers" in url:
        r.fulfill(status=200, content_type="application/json", body=json.dumps(LIST, ensure_ascii=False))
    else:
        r.fulfill(status=200, content_type="application/json",
                  body=json.dumps({"success": True, "list": [], "total": 0}, ensure_ascii=False))


errs = []
with sync_playwright() as p:
    b = p.chromium.launch(channel="msedge")
    ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2)
    ctx.add_init_script("try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
    pg = ctx.new_page()
    pg.on("pageerror", lambda e: errs.append("pageerror:" + str(e)))
    pg.on("console", lambda m: errs.append("console:" + m.text) if m.type == "error" else None)
    pg.route("**/merchant/api/app/**", lambda r: route(r, r.request.url, None))

    base = "http://127.0.0.1:%d/biz.html" % PORT

    # ① 列表态：直接深链
    pg.goto(base + "#s-revcust")
    pg.wait_for_timeout(700)
    rows = pg.eval_on_selector_all("#rcList .revrow", "e=>e.length")
    print("列表态行数:", rows, "| 头:", (pg.text_content("#rcHead") or "")[:40].replace("\n", " "))
    print("支付分组隐藏:", pg.eval_on_selector("#rcPayGrp", "e=>getComputedStyle(e).display"))
    pg.screenshot(path=str(OUT / "cust_list.png"), full_page=False)

    # ② 明细态：点第一行（壳会 activate 并带 cid）
    pg.click("#rcList .revrow")
    pg.wait_for_timeout(600)
    print("明细态 crumb:", (pg.text_content("#rcCrumb") or "").strip())
    print("明细态行数:", pg.eval_on_selector_all("#rcList .revrow", "e=>e.length"))
    print("支付分组显示:", pg.eval_on_selector("#rcPayGrp", "e=>getComputedStyle(e).display"))
    print("ledger 列:", pg.eval_on_selector("#rcPay", "e=>getComputedStyle(e).gridTemplateColumns"))
    pg.screenshot(path=str(OUT / "cust_detail.png"), full_page=False)

    # ③ 凭证（订单）
    pg.click("#rcList .revrow")
    pg.wait_for_timeout(600)
    print("凭证(订单) 金额:", (pg.text_content("#rdHead") or "").replace("\n", " ")[:60])
    print("凭证 kv 行:", pg.eval_on_selector_all("#rdBody .kv", "e=>e.length"))
    pg.screenshot(path=str(OUT / "cust_receipt_order.png"), full_page=False)

    # ④ 凭证（退款）：回列表 → 明细 → 点退款那行
    pg.goto(base + "#s-revcust&cid=13851918986")
    pg.wait_for_timeout(700)
    refunds = pg.eval_on_selector_all("#rcList .revrow", "e=>e.length")
    # 找 kind=REFUND 的那一行
    idx = pg.evaluate("""() => {
        const rows=[...document.querySelectorAll('#rcList .revrow')];
        return rows.findIndex(r=>r.dataset.kind==='REFUND');
    }""")
    print("明细行数:", refunds, "退款行下标:", idx)
    if idx >= 0:
        pg.locator("#rcList .revrow").nth(idx).click()
        pg.wait_for_timeout(600)
        print("凭证(退款):", (pg.text_content("#rdHead") or "").replace("\n", " ")[:60])
        pg.screenshot(path=str(OUT / "cust_receipt_refund.png"), full_page=False)

    # ⑤ 底部动作区
    acts = pg.eval_on_selector_all("#rdActs button", "e=>e.map(x=>x.textContent.trim())")
    print("凭证按钮:", acts)

    b.close()

print("\n控制台/页面错误:", errs if errs else "无")
print("截图目录:", OUT)
