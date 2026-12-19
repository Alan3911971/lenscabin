# -*- coding: utf-8 -*-
"""本地静态预览：验证 s-biz 经营首页的布局与四态（不连生产、不部署）

做法同 _shot_discount.py：
  1. 本地 http server 指向 _app_v2/split/
  2. init script 写 localStorage.lc_app_token，跳过登录守卫
  3. page.route 拦四个接口（/todo、/fission/withdraws、/board/stats、/my），
     回严格照后端真实字段构造的样例响应
  4. 手机视口 390x844 截图

四个场景分别守什么：
  manager  —— board/stats 成功（店长），全部真值都落位；
  guide    —— board/stats 返回 success:false（导购 403 的等价态），
              **不能弹错误、不能白屏**，门头显示「— / 店长可见」；
  empty    —— 待办全 0 + 提现 0，显示空态而不是硬凑三条；
  reload   —— 点页脚「重新读取」，四个接口会再打一遍。

★ 样例值不是编的漂亮数：金额用 0.00 / 计数用小整数，都是生产常见量级；
  「裂变新增」按后端口径是**本月**新增，页面文案必须是「本月 N 人」不是「今日」。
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

PORT = 8794

handler_holder = {}


def serve():
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(SPLIT))
    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.TCPServer(("127.0.0.1", PORT), handler) as httpd:
        httpd.serve_forever()


threading.Thread(target=serve, daemon=True).start()


def make_handler(payload):
    """只吃 route 一个参数。写成 `lambda route, body=payload` 会被 Playwright
    按位置参数个数把 Request 对象塞进 body（坑 #254）。"""
    def h(route):
        route.fulfill(status=200, content_type="application/json",
                      body=json.dumps(payload, ensure_ascii=False))
    return h


def board(ok=True, audit=2):
    if not ok:
        return {"success": False, "error": "无权查看经营数据（需要店长权限）"}
    return {
        "success": True,
        "generatedAt": "2026-11-09 15:52:10",
        "scope": "本店",
        "appStoreId": 1,
        "appRole": "MANAGER",
        "kpi": {
            "今日交易额": ["¥3,575.00", "累计 ¥18,240.00"],
            "今日订单数": ["2", "累计 88 笔"],
            "297分红待结": ["¥0.00", "297 结算单待分金额"],
            "裂变新增": ["3", "本月新增，累计 5 人"],
            "待审核内容": [str(audit), "待审 + 审核中"],
            "提现处理中": ["1", "待审核提现申请"],
            "在岗导购": ["3", "人均订单 29.3 笔"],
        },
        "ranks": {}, "tables": {}, "charts": {},
    }


def todo(pending=2, pickup=1, process=3, refund=1):
    def order(i, name, no, amt):
        return {"id": i, "orderNo": no, "consumerName": name,
                "actualPayAmount": amt, "status": "PAID"}
    return {
        "success": True,
        "counts": {"pendingDelivery": pending, "readyPickup": pickup,
                   "pendingProcess": process, "refundReview": refund},
        "pendingDeliveryList": [order(101, "王女士", "SO20261109001", 3575)],
        "readyPickupList": [order(102, "李先生", "SO20261109002", 899)],
        "pendingProcessList": [order(103, "张女士", "SO20261109003", 1280)],
        "refundReviewList": [{"id": 11, "orderNo": "SO20261108009",
                              "consumerName": "陈先生", "amount": 488,
                              "status": "SUBMITTED"}],
    }


def fission(n=1):
    return {
        "success": True,
        "list": [{"id": 21, "userId": 7, "amount": 120, "payMethod": "WECHAT",
                  "status": "PENDING", "realName": "赵女士"}] if n else [],
        "total": n, "pendingCount": n, "pendingAmount": 120 if n else 0,
    }


def me():
    return {"success": True,
            "profile": {"staffId": 2, "realName": "店长", "role": "MANAGER",
                        "storeId": 1, "guideProfileId": None},
            "permissions": {"canChangePrice": True, "canOperateDevice": True,
                            "canViewInventory": True}}


def payloads(board_ok=True, t=None, f=None, audit=2):
    return {
        "/merchant/api/app/board/stats": board(board_ok, audit),
        "/merchant/api/app/todo": t if t is not None else todo(),
        "/merchant/api/app/fission/withdraws": f if f is not None else fission(),
        "/merchant/api/app/my": me(),
    }


CASES = [
    # name, board 可用, todo, 提现, 内容待审数
    ("biz_manager", True, None, None, 2),
    ("biz_guide_denied", False, None, None, 2),
    ("biz_empty", True, todo(0, 0, 0, 0), fission(0), 2),
    ("biz_all_clear", True, todo(0, 0, 0, 0), fission(0), 0),
]


def install_routes(page, p, calls=None):
    """兜底必须先注册（Playwright route 是 LIFO，坑 #254）。"""
    page.route("**/merchant/api/app/**", lambda route: route.fulfill(
        status=200, content_type="application/json", body='{"success":true}'))
    for path, body in p.items():
        # ★ 单参数工厂，不写 `def h(route, path=path, body=body)`：
        #   Playwright 按 handler 位置参数个数传参，多写形参会把 Request 对象塞进来（坑 #254）。
        def make(path, body):
            def h(route):
                if calls is not None:
                    calls.append(path)
                route.fulfill(status=200, content_type="application/json",
                              body=json.dumps(body, ensure_ascii=False))
            return h
        # 具体接口后注册才能盖住兜底
        page.route("**" + path + "*", make(path, body))


def main():
    errors = []
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel="msedge", args=["--no-sandbox"])

        for name, bok, t, f, audit in CASES:
            ctx = browser.new_context(viewport={"width": 390, "height": 844},
                                      device_scale_factor=2)
            ctx.add_init_script(
                "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
            page = ctx.new_page()
            page.on("console", lambda m: errors.append(("console", m.type, m.text))
                    if m.type == "error" and "favicon" not in m.text else None)
            page.on("pageerror", lambda e: errors.append(("pageerror", str(e))))
            install_routes(page, payloads(bok, t, f, audit))
            page.goto(f"http://127.0.0.1:{PORT}/biz.html", wait_until="load")
            page.wait_for_timeout(1000)

            # 机械断言：把渲染结果读回来，而不是只看截图
            got = page.evaluate("""() => ({
              amt: (document.querySelector('#bzAmt')||{}).textContent,
              ord: (document.querySelector('#bzOrd')||{}).textContent,
              fis: (document.querySelector('#bzFis')||{}).textContent,
              wd:  (document.querySelector('#bzWd')||{}).textContent,
              todoN: (document.querySelector('#bzTodoN')||{}).textContent,
              aibar: (document.querySelector('#aibar')||{}).children.length,
              rows: (document.querySelector('#bzDecide')||{}).children.length,
              entryN: document.querySelectorAll('#bzDecide .entry').length,
              note: (document.querySelector('#bzNote')||{}).textContent.length,
            })""")
            print("case", name, json.dumps(got, ensure_ascii=False))
            if got["aibar"] != 4:
                errors.append(("aibar", name, "四格没渲染: %s" % got["aibar"]))
            if bok:
                if got["amt"] != "¥3,575.00":
                    errors.append(("amt", name, got["amt"]))
                if "本月" not in (got["fis"] or ""):
                    errors.append(("fis", name, "裂变没写本月口径: %s" % got["fis"]))
            else:
                if "店长可见" not in (got["ord"] or ""):
                    errors.append(("denied", name, "导购没降级: %s" % got["ord"]))
                if got["amt"] != "—":
                    errors.append(("denied-amt", name, got["amt"]))
            if name == "biz_all_clear":
                empty_txt = page.eval_on_selector("#bzDecide", "e => e.textContent")
                if "现在没有需要你决定" not in empty_txt:
                    errors.append(("empty", name, "全空时没显示空态文案: %s" % empty_txt[:60]))
            elif bok and not (got["rows"] > 0):
                errors.append(("rows", name, "待办条没渲染"))
            # 分组计数必须与列表条数 1:1（直接数 .entry，空态块不计入）
            if str(got["todoN"]) != str(got["entryN"]):
                errors.append(("todoN", name,
                               "分组计数 %s 与待办 %s 条不一致" % (got["todoN"], got["entryN"])))
            page.screenshot(path=str(OUT / f"{name}.png"))
            # 下半屏：知遇会员六格 + 今日需要你决定 + 页脚口径
            page.eval_on_selector("#s-biz .scroll", "e => { e.scrollTop = e.scrollHeight; }")
            page.wait_for_timeout(300)
            page.screenshot(path=str(OUT / f"{name}_bottom.png"))
            print("shot", name)
            ctx.close()

        # ---- 交互 1：点「重新读取」，四个接口应再打一遍 ----
        ctx = browser.new_context(viewport={"width": 390, "height": 844},
                                  device_scale_factor=2)
        ctx.add_init_script(
            "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
        page = ctx.new_page()
        page.on("pageerror", lambda e: errors.append(("pageerror", str(e))))
        calls = []
        install_routes(page, payloads(True), calls)
        page.goto(f"http://127.0.0.1:{PORT}/biz.html", wait_until="load")
        page.wait_for_timeout(900)
        before = len(calls)
        page.eval_on_selector("#s-biz .scroll", "e => { e.scrollTop = e.scrollHeight; }")
        page.wait_for_timeout(200)
        btn = page.query_selector('#bzNote [data-bzact="reload"]')
        if not btn:
            errors.append(("reload", "页脚找不到重新读取按钮"))
        else:
            btn.click()
            page.wait_for_timeout(900)
            after = len(calls)
            print("reload calls", before, "->", after)
            if after <= before:
                errors.append(("reload", "点了重读但接口没再打: %d -> %d" % (before, after)))
            page.screenshot(path=str(OUT / "biz_reload.png"))
        ctx.close()

        # ---- 交互 2：aibar 四格点击应带 data-seg 跳到 orders 深链 ----
        ctx = browser.new_context(viewport={"width": 390, "height": 844},
                                  device_scale_factor=2)
        ctx.add_init_script(
            "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
        page = ctx.new_page()
        page.on("pageerror", lambda e: errors.append(("pageerror", str(e))))
        install_routes(page, payloads(True))
        page.goto(f"http://127.0.0.1:{PORT}/biz.html", wait_until="load")
        page.wait_for_timeout(900)
        cell = page.query_selector('#aibar .g[data-seg="ship"] .n')
        segval = page.eval_on_selector('#aibar .g[data-seg="ship"]',
                                       "e => e.getAttribute('data-go')")
        print("aibar ship:", (cell.inner_text() if cell else None), "go=", segval)
        if segval != "orders":
            errors.append(("aibar-go", "四格没挂 data-go=orders"))
        ctx.close()

        browser.close()

    print("\n=== errors ===")
    for i, e in enumerate(errors, 1):
        print("  ERR%d %s" % (i, repr(e)))
    print("总计", len(errors), "个错误")
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
