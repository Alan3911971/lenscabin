# -*- coding: utf-8 -*-
"""本地静态预览：验证 s-cash 提现审核（不连生产、不部署、所有写操作都是 mock）

★ 这屏的 POST /{id}/pay 在真实环境会**发起微信商家转账**。本脚本绝不连生产，
  所有接口都由 page.route 返回照后端字段构造的样例；写操作只验证请求发出与
  结果渲染，不产生任何资金动作。

做法同 _shot_bizhome.py：本地 http server 指向 _app_v2/split/，
init script 写 localStorage.lc_app_token 跳过登录守卫，深链 #s-cash 直接进屏。

守的关键不变式：
  1. 进屏无条件重拉（防拿缓存待审列表重复放款）
  2. 打款结果**只显示服务端 message 原文**：WAIT_USER_CONFIRM 不能显示成「已打款成功」
  3. 硬阻断（无 openid ⇒ payable=false）禁用确认；软阻断（≥2000 缺实名）给姓名输入框
  4. 驳回原因空不发请求；失败信息留在卡片里而不是一闪而过
  5. 403 如实提示「未产生任何资金动作」，不按 role 预判
  6. 目录写死的「2 笔待审」被真值联动
"""
import json
import os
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

PORT = 8795

handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(SPLIT))
socketserver.TCPServer.allow_reuse_address = True
threading.Thread(
    target=lambda: socketserver.TCPServer(("127.0.0.1", PORT), handler).serve_forever(),
    daemon=True,
).start()

STATUS_CN = {"PENDING": "待审核", "PAID": "已打款", "REJECTED": "已驳回",
             "PROCESSING": "处理中", "FAILED": "失败"}


def wrow(wid, amount, status, name, created="11-09 10:12", remark=None):
    """照 MerchantFissionAppApiController.brief() 的真实字段构造，不编额外字段。"""
    return {
        "id": wid, "userId": 6 + wid, "planId": 1,
        "amount": amount, "feeAmount": 0,
        "status": status, "statusCn": STATUS_CN.get(status, status),
        "payMethod": "WECHAT", "payAccount": None, "realName": name,
        "auditRemark": remark, "transferStatus": None,
        "outBillNo": None, "transferBillNo": None, "transferErr": None,
        "createdAt": "2026-11-09T10:12:30", "paidAt": None,
        "createdText": created,
    }


def normal_list():
    rows = [
        wrow(21, 120.00, "PENDING", "赵女士"),
        wrow(22, 200.00, "PENDING", "钱先生", "11-09 09:40"),
        wrow(19, 88.00, "PAID", "孙女士", "11-08 16:20"),
        wrow(18, 300.00, "REJECTED", "周先生", "11-08 11:05", "银行卡信息不符"),
        wrow(17, 50.00, "PAID", "吴女士", "11-07 09:31"),
    ]
    return {"success": True, "list": rows, "total": len(rows),
            "pendingCount": 2, "pendingAmount": 320.00}


def empty_list():
    return {"success": True, "list": [], "total": 0,
            "pendingCount": 0, "pendingAmount": 0}


def big_list():
    """第一笔改成 2,500 元（触发微信「≥2,000 必须实名」硬规则）。"""
    d = normal_list()
    d["list"][0] = wrow(21, 2500.00, "PENDING", "赵女士")
    d["pendingAmount"] = 2700.00
    return d


def detail(wid, **kw):
    d = dict(wrow(wid, 120.00, "PENDING", "赵女士"))
    d.update({
        # ★ 项目所有接口响应都以 success 裁决（request() 原样透传 JSON），
        #   mock 漏了这个字段 ⇒ loadDetail 判失败 ⇒ S.detail 不落 ⇒
        #   确认区既没自检也没姓名框，还会伪装成「硬阻断生效」。
        "success": True,
        "planTitle": "297 知遇会员", "planPrice": 297,
        "level1Rate": 0.10, "level2Rate": 0.05,
        "memberBalance": 480.00, "memberTotalEarned": 1200.00,
        "directCount": 3, "teamCount": 8,
        "hasOpenid": True, "payable": True, "needRealName": False,
    })
    d.update(kw)
    return d


def cfg(**kw):
    """默认一套「全部正常」的配置；每个场景只覆盖自己关心的那一项。"""
    c = {
        "list": normal_list(),
        "detail": detail(21),
        "pay": {"success": True, "message": "已打款成功", "state": "SUCCESS",
                "outBillNo": "FW1721", "transferBillNo": "TB998",
                "packageInfo": "mock"},
        "reject": {"success": True, "message": "已驳回，金额已退回对方余额"},
        "pay_status": 200,
        "mark_written": True,
    }
    c.update(kw)
    return c


def install_routes(page, c, calls=None):
    """兜底先注册（Playwright route 是 LIFO，坑 #254）。

    提现相关全部走**一个** dispatch handler：list / detail / pay / reject 共享
    `/fission/withdraws` 前缀，用多个 glob 互相覆盖极易顺序出错，
    改成按 URL 后缀 + HTTP method 分发更可靠。
    """
    page.route("**/merchant/api/app/**", lambda route: route.fulfill(
        status=200, content_type="application/json", body='{"success":true}'))

    def h(route):
        req = route.request
        url = req.url.split("?")[0].rstrip("/")
        if url.endswith("/pay"):
            key, status = "pay", c.get("pay_status", 200)
        elif url.endswith("/reject"):
            key, status = "reject", 200
        elif url.rsplit("/", 1)[-1].isdigit():
            key, status = "detail", 200
        else:
            key, status = "list", 200
        if calls is not None:
            calls.append((req.method, key))
        # 写成功后让重拉返回「这单已不在待审」——否则截图会出现
        # 「已打款成功」但卡片还挂在待审里的自相矛盾（坑 #256 的同款形态）。
        body = c.get(key, {"success": True})
        if os.environ.get("SHOT_DEBUG"):
            print("route", req.method, key, url)
        if c.get("mark_written") and body.get("success") and key in ("pay", "reject"):
            new_status = "PROCESSING" if key == "pay" else "REJECTED"
            for r in c.get("list", {}).get("list", []):
                if r["id"] == 21:
                    r["status"] = new_status
                    r["statusCn"] = STATUS_CN.get(new_status, new_status)
            rows = c["list"]["list"]
            c["list"]["pendingCount"] = sum(1 for r in rows if r["status"] == "PENDING")
            # 笔数变了合计也必须跟着变，否则页头会出现「1 笔 合计 ¥320.00」
            # 这种数字对、页面自相矛盾的形态（坑 #256 同款）
            c["list"]["pendingAmount"] = sum(
                r["amount"] for r in rows if r["status"] == "PENDING")
        route.fulfill(status=status, content_type="application/json",
                      body=json.dumps(body, ensure_ascii=False))

    # ★ 必须是 `withdraws**`：Playwright glob 里单个 `*` 不跨 `/`，
    #   `withdraws*` 只匹配到列表和带 query 的 URL，匹配不到 /21、/21/pay、/21/reject，
    #   那三类会掉进兜底 {"success":true} —— 表现为「写操作没发、结果全是默认文案」。
    page.route("**/merchant/api/app/fission/withdraws**", h)


def new_page(browser, c, errors, calls=None):
    ctx = browser.new_context(viewport={"width": 390, "height": 844},
                              device_scale_factor=2)
    ctx.add_init_script(
        "try{localStorage.setItem('lc_app_token','preview-token')}catch(e){}")
    page = ctx.new_page()
    # 静态预览里浏览器会顺带请求 favicon.ico，控制台会报
    # "Failed to load resource: net::ERR_CONNECTION_REFUSED" —— 与页面脚本无关，
    # 单独用 requestfailed 打出来确认，不计入错误。
    page.on("console", lambda m: errors.append(("console", m.type, m.text))
            if m.type == "error" and not any(
                x in m.text for x in ("favicon", "Failed to load resource")) else None)
    page.on("requestfailed", lambda r: print("requestfailed:", r.url))
    page.on("pageerror", lambda e: errors.append(("pageerror", str(e))))
    install_routes(page, c, calls)
    page.goto(f"http://127.0.0.1:{PORT}/biz.html#s-cash", wait_until="load")
    # ★ 不等固定 sleep：冷启动时脚本/接口回来得慢，900ms 偶发拿到空渲染
    #   （表现是首页全空、后面场景却全绿）。所有场景 #cashPend 都至少有一个子节点
    #   （卡片 / 空态块 / 失败重读块），等它出现才是真的渲染完了。
    page.wait_for_function(
        "() => { const e = document.querySelector('#cashPend');"
        " return e && e.children.length > 0; }", timeout=10000)
    page.wait_for_timeout(120)
    return ctx, page


def shot(page, name, bottom=True):
    page.screenshot(path=str(OUT / f"{name}.png"))
    if bottom:
        page.eval_on_selector("#s-cash .scroll", "e => { e.scrollTop = e.scrollHeight; }")
        page.wait_for_timeout(250)
        page.screenshot(path=str(OUT / f"{name}_bottom.png"))


def read(page):
    return page.evaluate("""() => ({
      head: (document.querySelector('#cashHead')||{}).textContent || '',
      pendN: (document.querySelector('#cashPendN')||{}).textContent || '',
      doneN: (document.querySelector('#cashDoneN')||{}).textContent || '',
      pendCards: document.querySelectorAll('#cashPend .mcard').length,
      doneRows: document.querySelectorAll('#cashDone .lr').length,
      badge: (document.querySelector('.wdpend[data-suf]')||{}).textContent || '',
      err: document.querySelector('#cashPend [data-cact="reload"]') ? 1 : 0,
      flash: (document.querySelector('#cashHead')||{}).textContent || '',
      confirmDisabled: (() => { const b=document.querySelector('[data-cact="pay-do"]');
                                 return b ? b.disabled : null; })(),
      nameInput: !!document.querySelector('[data-cfield="realName"]'),
      remarkInput: !!document.querySelector('[data-cfield="remark"]'),
      ruleVisible: (() => { const r=document.querySelector('#cashRule');
                            return r ? r.style.display !== 'none' : null; })(),
    })""")


def main():
    errors = []
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel="msedge", args=["--no-sandbox"])

        # ---------- 静态场景 ----------
        static = [
            ("cash_manager", cfg()),
            ("cash_empty", cfg(list=empty_list())),
            ("cash_load_fail", cfg(list={"success": False, "message": "读提现列表失败：mock"})),
            ("cash_block_openid", cfg(detail=detail(
                21, hasOpenid=False, payable=False,
                blockReason="该用户没有小程序 openid，无法发起商家转账（让顾客重新授权登录）"))),
            ("cash_realname", cfg(
                list=big_list(),
                detail=detail(21, amount=2500.00, needRealName=True, realName=None,
                              blockReason="金额 ≥ 2000 元，微信要求收款人真实姓名，这单没填"))),
        ]
        for name, c in static:
            ctx, page = new_page(browser, c, errors)
            if name in ("cash_block_openid", "cash_realname"):
                page.click('#s-cash [data-cact="pay-open"]')
                page.wait_for_timeout(350)
            got = read(page)
            print("case", name, json.dumps(got, ensure_ascii=False))
            if name == "cash_manager":
                if got["pendCards"] != 2 or got["doneRows"] != 3:
                    errors.append(("manager", name, f"列表条数错: {got}"))
                if "2 笔" not in got["pendN"] or "全部 3 笔" not in got["doneN"]:
                    errors.append(("managerN", name, f"分组计数错: {got['pendN']} / {got['doneN']}"))
                if "2 笔待审 · 会员提现" not in got["badge"]:
                    errors.append(("badge", name, "目录徽标没联动: " + got["badge"]))
            elif name == "cash_empty":
                if "现在没有待审的提现申请" not in (page.eval_on_selector(
                        "#cashPend", "e => e.textContent") or ""):
                    errors.append(("empty", name, "没显示空态"))
            elif name == "cash_load_fail":
                if not got["err"]:
                    errors.append(("err", name, "列表失败没给重读按钮"))
            elif name == "cash_block_openid":
                if got["confirmDisabled"] is not True:
                    errors.append(("hardblock", name, "无 openid 竟没禁用确认打款"))
                if "openid" not in (page.eval_on_selector("#cashPend", "e => e.textContent") or ""):
                    errors.append(("hardblock-tip", name, "没显示阻断原因"))
            elif name == "cash_realname":
                if not got["nameInput"]:
                    errors.append(("softblock", name, "≥2000 缺实名没给姓名输入框"))
                if got["confirmDisabled"] is True:
                    errors.append(("softblock", name, "软阻断被当成硬阻断禁用了确认按钮"))
            shot(page, name)
            ctx.close()

        # ---------- 交互场景 ----------
        # 每个都走「点通过并打款 → 等自检 → 点确认打款」，验证结果文案与请求
        pay_cases = [
            ("cash_pay_success", cfg(), "已打款成功", ["已打款成功"], ["等对方在微信里确认收款"]),
            ("cash_pay_wait", cfg(pay={"success": True, "state": "WAIT_USER_CONFIRM",
                                        "message": "已提交，等对方在微信里确认收款"}),
             "受理中", ["等对方在微信里确认收款"], ["已打款成功"]),
            ("cash_pay_wx_reject", cfg(pay={"success": False,
                                             "message": "微信拒绝了这次转账：收款账户异常",
                                             "state": "FAIL"}),
             "微信拒绝", ["微信拒绝了这次转账"], ["已打款成功"]),
            ("cash_pay_403", cfg(pay={"success": False,
                                       "message": "需要店长权限"}, pay_status=403),
             "403", ["没有店长权限", "未产生任何资金动作"], ["已打款成功"]),
        ]
        for name, c, tag, must, mustnot in pay_cases:
            calls = []
            ctx, page = new_page(browser, c, errors, calls)
            page.click('#s-cash [data-cact="pay-open"]')
            page.wait_for_timeout(300)
            btn = page.query_selector('#s-cash [data-cact="pay-do"]')
            if not btn:
                errors.append(("no-confirm", name, "没渲染确认打款按钮"))
                ctx.close()
                continue
            btn.click()
            page.wait_for_timeout(700)
            txt = page.eval_on_selector("#cashHead", "e => e.textContent")
            print("pay", name, "|", (txt or "")[:150].replace("\n", " "))
            for s in must:
                if s not in (txt or ""):
                    errors.append(("pay-text", name, f"结果缺「{s}」"))
            for s in mustnot:
                if s in (txt or ""):
                    errors.append(("pay-forbidden", name, f"结果不该出现「{s}」"))
            # 成功后重拉：笔数与合计必须同步变化，且脚注不能对失败态说「以回调为准」
            if name == "cash_pay_success" and "¥320.00" in (txt or ""):
                errors.append(("pay-amount", name, "打款后合计没跟着减"))
            if name in ("cash_pay_wx_reject", "cash_pay_403"):
                if "没有产生资金动作" not in (txt or ""):
                    errors.append(("pay-note", name, "失败态脚注没说明未产生资金动作"))
                if "以微信回调为准" in (txt or ""):
                    errors.append(("pay-note", name, "失败态不该说以回调为准"))
            if ("POST", "pay") not in calls:
                errors.append(("pay-call", name, "没发出 pay 请求"))
            shot(page, name, bottom=False)
            ctx.close()

        # 驳回：空原因不发请求；填了原因才发，且显示服务端原文
        for name, fill, expect_call in [("cash_reject_empty", "", False),
                                        ("cash_reject_ok", "银行卡信息不符", True)]:
            calls = []
            ctx, page = new_page(browser, cfg(), errors, calls)
            page.click('#s-cash [data-cact="reject-open"]')
            page.wait_for_timeout(250)
            if fill:
                page.fill('#s-cash [data-cfield="remark"]', fill)
            page.click('#s-cash [data-cact="reject-do"]')
            page.wait_for_timeout(600)
            called = ("POST", "reject") in calls
            print("reject", name, "called=", called)
            if called != expect_call:
                errors.append(("reject-call", name,
                               f"期望发请求={expect_call} 实际={called}"))
            if expect_call and "已驳回，金额已退回对方余额" not in (
                    page.eval_on_selector("#cashHead", "e => e.textContent") or ""):
                errors.append(("reject-text", name, "没显示服务端驳回原文"))
            if expect_call and "金额已退回会员余额" not in (
                    page.eval_on_selector("#cashHead", "e => e.textContent") or ""):
                errors.append(("reject-note", name, "驳回成功脚注不对"))
            shot(page, name, bottom=False)
            ctx.close()

        # 重读 + 规则按钮 + 进屏重拉
        calls = []
        ctx, page = new_page(browser, cfg(), errors, calls)
        before = calls.count(("GET", "list"))
        page.click('#s-cash [data-act="cash-rule"]')
        page.wait_for_timeout(150)
        if read(page)["ruleVisible"] is not False:
            errors.append(("rule", "收起说明块失败"))
        page.click('#s-cash [data-act="cash-rule"]')
        page.wait_for_timeout(150)
        if read(page)["ruleVisible"] is not True:
            errors.append(("rule", "展开说明块失败"))
        # 模拟退屏再进屏：应无条件重拉
        page.evaluate("""() => {
          document.querySelectorAll('.screen').forEach(s => s.classList.remove('on'));
          document.getElementById('s-biz').classList.add('on');
          const ev = new CustomEvent('screen:enter', {detail:{id:'cash', params:{}}});
          document.dispatchEvent(ev);
        }""")
        page.wait_for_timeout(700)
        after = calls.count(("GET", "list"))
        print("reenter list calls", before, "->", after)
        if after <= before:
            errors.append(("reenter", f"进屏没重拉列表 {before}->{after}"))
        ctx.close()

        # 列表失败后点重读恢复
        calls = []
        c = cfg(list={"success": False, "message": "读提现列表失败：mock"})
        ctx, page = new_page(browser, c, errors, calls)
        c["list"] = normal_list()
        page.click('#s-cash [data-cact="reload"]')
        page.wait_for_timeout(600)
        got = read(page)
        print("reload pendCards", got["pendCards"])
        if got["pendCards"] != 2:
            errors.append(("reload", "重读后没恢复列表"))
        ctx.close()

        browser.close()

    print("\n=== errors ===")
    for i, e in enumerate(errors, 1):
        print(f"  ERR {i}. {e}")
    print(f"总计 {len(errors)} 个错误")
    if errors:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
