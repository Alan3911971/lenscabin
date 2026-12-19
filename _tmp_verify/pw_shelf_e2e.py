#!/usr/bin/env python3
"""生产 Playwright：真机同款 H5 的 AI 对话上架全链路
1) API 登录拿 token 注入 localStorage  2) 进销存 Agent 发中文指令
3) 等待确认卡渲染  4) 点「确认上架」  5) 截图 + 打印对话文本
"""
import json
import urllib.request

from playwright.sync_api import sync_playwright

BASE = "http://127.0.0.1:8090"
SITE = "https://lenscabin.com/storeapp"


def login():
    req = urllib.request.Request(
        BASE + "/merchant/api/app/login",
        data=json.dumps({"username": "li", "password": "123123"}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    return json.load(urllib.request.urlopen(req)).get("token", "")


def main():
    tok = login()
    print("token_len =", len(tok))
    with sync_playwright() as p:
        b = p.chromium.launch(args=["--no-zygote", "--no-sandbox"])
        ctx = b.new_context(viewport={"width": 390, "height": 844},
                            user_agent="Mozilla/5.0 (Linux; Android 13; iPhone) AppleWebKit/537.36 "
                                       "(KHTML, like Gecko) Chrome/120 Mobile Safari/537.36")
        page = ctx.new_page()
        page.goto(SITE + "/login.html", wait_until="domcontentloaded")
        page.evaluate("t => localStorage.setItem('lc_app_token', t)", tok)
        page.goto(SITE + "/ai.html", wait_until="domcontentloaded")
        page.wait_for_timeout(2500)
        page.screenshot(path="/tmp/pw1_pick.png")

        page.click('.ag[data-agent="GOODS"]')
        page.wait_for_timeout(1500)
        page.fill("#aiInput", "把复古金丝边框眼镜上架到商城")
        page.click("#aiSend")
        print("已发送，等待 Agent 执行（最长 90s）…")
        # 等「确认上架」按钮出现（pending 卡片）
        btn = page.wait_for_selector('[data-shelvexec]', timeout=90000)
        print("pending 按钮已出现:", btn.inner_text())
        page.screenshot(path="/tmp/pw2_pending.png", full_page=False)

        body_before = page.inner_text("#aiBody")
        print("=== 对话文本（确认前）===")
        print(body_before[-700:])

        btn.click()
        page.wait_for_timeout(6000)
        page.screenshot(path="/tmp/pw3_done.png")
        print("=== 对话文本（确认后）===")
        print(page.inner_text("#aiBody")[-500:])
        ctx.close()
        b.close()


if __name__ == "__main__":
    main()
