# -*- coding: utf-8 -*-
"""本地静态预览：验证 s-discount 折扣屏的布局与四态（不连生产、不部署）

做法同 _shot_cust.py：
  1. 本地 http server 指向 _app_v2/split/
  2. init script 写 localStorage.lc_app_token，跳过登录守卫
  3. page.route 拦 /merchant/api/app/discounts*，回构造的样例响应
     （字段名严格照 MerchantAppDiscountController 的真实返回）
  4. 手机视口 390x844 截图

为什么要拦接口：这屏内容 100% 由 page-discount.js 渲染，不灌数据截出来是空壳。

★ 样例数据的取值都来自生产实测，不是编的漂亮数：
  · 多副折扣 0 行（lc_multi_discount 生产就是 0 行）
  · 首单折扣 enabled=1 但 end_time=2026-10-31 23:59 已过期（生产真实状态）
  · 88 单里 0 单吃到首单折扣（first_order_discount 全 NULL）
  · 公告文案开头那个「?」是库里真存的（早期写入时表情符号丢了），
    不是渲染 bug —— 照原样显示才对，前端不许美化数据。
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

PORT = 8793

handler_holder = {}


def serve():
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(SPLIT))
    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.TCPServer(("127.0.0.1", PORT), handler) as httpd:
        httpd.serve_forever()


threading.Thread(target=serve, daemon=True).start()


def make_handler(payload):
    """返回只吃掉 route 一个参数的处理器。

    ⚠️ 不要写成 `lambda route, body=payload`：Playwright 按 handler 的**位置参数个数**
    决定传几个实参（`handler(route, route.request)[:arg_count]`），声明两个参数时
    body 会被赋成 Request 对象，随后 json.dumps(Request) 直接抛 TypeError。
    """
    def h(route):
        route.fulfill(status=200, content_type="application/json",
                      body=json.dumps(payload, ensure_ascii=False))
    return h


def resp(multi_list, first):
    """按 MerchantAppDiscountController.buildFirst() 的字段结构造响应"""
    active = first.get("enabled") == 1 and not first.get("expired")
    return {
        "success": True,
        "storeId": 1,
        "multi": {
            "total": len(multi_list),
            "activeCount": sum(1 for d in multi_list if d.get("active")),
            "list": multi_list,
            "settlementWired": False,
            "settlementNote": "开单与结算代码没有读这张表，配了不会影响成交金额",
        },
        "first": first,
        "hits": {
            "firstOrders": 0,
            "firstAmount": 0,
            "multiOrders": None,
            "multiReason": "订单表没有多副折扣字段，结算也未接入，无法统计命中订单",
        },
    }


def first_cfg(**kw):
    d = {
        "exists": True, "id": 1, "enabled": 1, "discountRate": 0.80, "rateCn": "8 折",
        "endTime": "2026-10-31 23:59", "endTimeInput": "2026-10-31T23:59",
        "expired": True, "active": False,
        "stateKey": "EXPIRED", "stateText": "已过期",
        "reason": "到期时间 2026-10-31 23:59 已过，9 天新客下单不再打折",
        "noticeEnabled": 1,
        "noticeText": "? 新用户首单享 8 折优惠 · 免费镜片升级 · 30 天无理由退换",
        "noticePreview": None,
        "updatedAt": "2026-10-17 08:51",
    }
    d.update(kw)
    return d


# ① 生产真实态：多副 0 行 + 首单已过期
REAL = resp([], first_cfg())

# ② 首单生效中（验生效渲染 + 公告预览）
ACTIVE = resp([], first_cfg(
    endTime="2026-12-31 23:59", endTimeInput="2026-12-31T23:59",
    expired=False, active=True,
    stateKey="ACTIVE", stateText="生效中",
    reason="有效期至 2026-12-31 23:59，首单客下单自动打折",
    noticePreview="? 新用户首单享 8 折优惠 · 免费镜片升级 · 30 天无理由退换 ｜ 限时至 12月31日 23:59 截止",
))

# ③ 多副有阶梯（验非空列表；数据是假设态，用来说明排布）
MULTI = resp([
    {"id": 3, "count": 2, "unit": "副", "discountPercent": 0.90, "percentCn": "9 折",
     "status": "ACTIVE", "active": True, "createdAt": "2026-10-17 07:40"},
    {"id": 4, "count": 3, "unit": "副", "discountPercent": 0.85, "percentCn": "8.5 折",
     "status": "ACTIVE", "active": True, "createdAt": "2026-10-17 07:41"},
    {"id": 5, "count": 4, "unit": "副", "discountPercent": 0.80, "percentCn": "8 折",
     "status": "DISABLED", "active": False, "createdAt": "2026-10-17 07:42"},
], first_cfg())

CASES = [
    ("discount_multi_empty", "#s-discount", REAL),
    ("discount_first_expired", "#s-discount&tab=first", REAL),
    ("discount_first_active", "#s-discount&tab=first", ACTIVE),
    ("discount_multi_list", "#s-discount", MULTI),
]


def main():
    errors = []
    with sync_playwright() as pw:
        # 用本机已装的 Edge（ms-playwright 目录里只有 ffmpeg/winldd，
        # chromium headless shell 没装）。_shot_cust.py 也是这么起的。
        browser = pw.chromium.launch(channel="msedge", args=["--no-sandbox"])
        for name, hash_, payload in CASES:
            ctx = browser.new_context(viewport={"width": 390, "height": 844},
                                      device_scale_factor=2)
            ctx.add_init_script(
                "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
            page = ctx.new_page()
            page.on("console", lambda m: errors.append(("console", m.type, m.text))
                    if m.type == "error" else None)
            page.on("pageerror", lambda e: errors.append(("pageerror", str(e))))
            page.on("requestfailed", lambda r: errors.append(("reqfail", r.url)))

            # ⚠️ Playwright 的 route 是「后注册先匹配」(LIFO)：兜底必须先注册，
            #    具体接口后注册才能盖住它。顺序反了会全落进兜底，页面拿不到真字段。
            page.route("**/merchant/api/app/**", lambda route: route.fulfill(
                status=200, content_type="application/json", body='{"success":true}'))
            page.route("**/merchant/api/app/discounts*", make_handler(payload))

            page.goto(f"http://127.0.0.1:{PORT}/biz.html{hash_}", wait_until="load")
            page.wait_for_timeout(900)
            page.screenshot(path=str(OUT / f"{name}.png"))
            print("shot", name)
            # 首单折扣页签下半屏（公告预览 / 生效判定）要滚下去才看得到，
            # 只截首屏等于没验证那两块 —— 公告预览是本屏唯一「顾客看到什么」的证据。
            if name.startswith("discount_first"):
                page.eval_on_selector("#s-discount .scroll",
                                      "e => { e.scrollTop = e.scrollHeight; }")
                page.wait_for_timeout(350)
                page.screenshot(path=str(OUT / f"{name}_bottom.png"))
                print("shot", name + "_bottom")
            ctx.close()

        # ---- 附加：目录「首单折扣」入口应落在首单页签（验 data-tab 生效）----
        ctx = browser.new_context(viewport={"width": 390, "height": 844},
                                  device_scale_factor=2)
        ctx.add_init_script(
            "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
        page = ctx.new_page()
        page.on("pageerror", lambda e: errors.append(("pageerror", str(e))))
        page.route("**/merchant/api/app/**", lambda route: route.fulfill(
            status=200, content_type="application/json", body='{"success":true}'))
        page.route("**/merchant/api/app/discounts*", make_handler(REAL))
        page.goto(f"http://127.0.0.1:{PORT}/biz.html#s-all", wait_until="load")
        page.wait_for_timeout(700)
        # 目录里点「首单折扣」
        btn = page.query_selector('#s-all button[data-go="discount"][data-tab="first"]')
        if not btn:
            errors.append(("entry", "目录里找不到 data-tab=first 的首单折扣入口"))
        else:
            btn.click()
            page.wait_for_timeout(900)
            on_first = page.eval_on_selector(
                '#s-discount [data-dsk="first"]',
                "e => e.classList.contains('on')") if page.query_selector('#s-discount [data-dsk="first"]') else None
            if not on_first:
                errors.append(("entry", "点了「首单折扣」入口，但页签没切到 first"))
            page.screenshot(path=str(OUT / "discount_entry_first.png"))
            print("shot discount_entry_first")
        ctx.close()

        # ---- 交互验证：改折扣率 → 点保存 → 验 PUT 真的发出且参数对 ----
        ctx = browser.new_context(viewport={"width": 390, "height": 844},
                                  device_scale_factor=2)
        ctx.add_init_script(
            "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
        page = ctx.new_page()
        page.on("pageerror", lambda e: errors.append(("pageerror", str(e))))

        sent = {}

        def on_save(route):
            req = route.request
            sent["method"] = req.method
            try:
                sent["body"] = json.loads(req.post_data or "{}")
            except Exception:
                sent["body"] = req.post_data
            # 回「生效中」——模拟后端把 endTime 改成未来
            back = dict(ACTIVE)
            route.fulfill(status=200, content_type="application/json",
                          body=json.dumps({"success": True, "first": back["first"]},
                                          ensure_ascii=False))

        page.route("**/merchant/api/app/**", lambda route: route.fulfill(
            status=200, content_type="application/json", body='{"success":true}'))
        page.route("**/merchant/api/app/discounts*", make_handler(REAL))
        page.route("**/merchant/api/app/discounts/first-order", on_save)

        page.goto(f"http://127.0.0.1:{PORT}/biz.html#s-discount&tab=first", wait_until="load")
        page.wait_for_timeout(900)
        page.fill("#inRate", "0.85")
        page.fill("#inEnd", "2026-12-31T23:59")
        page.click('#s-discount [data-dsact="save"]')
        page.wait_for_timeout(1100)
        page.screenshot(path=str(OUT / "discount_first_saved.png"))
        print("shot discount_first_saved")

        if sent.get("method") != "PUT":
            errors.append(("save", "保存没有发 PUT，实际 %r" % (sent.get("method"),)))
        b = sent.get("body") or {}
        if not isinstance(b, dict):
            errors.append(("save", "提交体不是 JSON：%r" % (b,)))
        else:
            if str(b.get("discountRate")) != "0.85":
                errors.append(("save", "discountRate 应为 0.85，实际 %r" % (b.get("discountRate"),)))
            if b.get("endTime") != "2026-12-31T23:59":
                errors.append(("save", "endTime 应为 2026-12-31T23:59，实际 %r" % (b.get("endTime"),)))
            if b.get("enabled") != 1:
                errors.append(("save", "enabled 应为 1，实际 %r" % (b.get("enabled"),)))
        # 保存后应显示服务端回的状态（生效中）
        state = page.eval_on_selector(
            "#dsFirst .tag", "e => e.textContent.trim()") if page.query_selector("#dsFirst .tag") else None
        if state != "生效中":
            errors.append(("save", "保存后状态应显示「生效中」，实际 %r" % (state,)))
        ctx.close()

        # ---- 交互验证：填 80 应被前端拦下，不发请求 ----
        ctx = browser.new_context(viewport={"width": 390, "height": 844})
        ctx.add_init_script(
            "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
        page = ctx.new_page()
        hits = {"n": 0}

        def count_put(route):
            hits["n"] += 1
            route.fulfill(status=200, content_type="application/json",
                          body='{"success":true}')

        page.route("**/merchant/api/app/**", lambda route: route.fulfill(
            status=200, content_type="application/json", body='{"success":true}'))
        page.route("**/merchant/api/app/discounts*", make_handler(REAL))
        page.route("**/merchant/api/app/discounts/first-order", count_put)
        page.goto(f"http://127.0.0.1:{PORT}/biz.html#s-discount&tab=first", wait_until="load")
        page.wait_for_timeout(900)
        page.fill("#inRate", "80")
        page.click('#s-discount [data-dsact="save"]')
        page.wait_for_timeout(700)
        if hits["n"] != 0:
            errors.append(("validate", "填 80 时不该发请求，实际发了 %d 次" % hits["n"]))
        ctx.close()

        browser.close()

    print("\n=== 控制台/请求异常 ===")
    if not errors:
        print("无（0 控制台错误、0 失败请求）")
    else:
        for e in errors[:20]:
            print(" ", e)


if __name__ == "__main__":
    main()
