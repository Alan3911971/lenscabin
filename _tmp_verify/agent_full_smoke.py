#!/usr/bin/env python3
"""App AI 屏 15 岗位全量冒烟（2026-11-18 07:05）：
- ENGINE 7 岗：真调模型，轮询到终态，记录 status/tokens/stopReason/answer 摘要
- ORDER：走原有 /ai/text 两段式第一段（只出草稿预检，不建单）
- REDIRECT 5 岗：验 chat 端点不建任务、无 taskId（零模型调用）
- UNAVAILABLE 2 岗：验如实拒绝
结果写 /tmp/agent_smoke_result.json 并逐行打印。
"""
import json
import sys
import time
import urllib.request
import urllib.error

BASE = "http://127.0.0.1:8090"
OUT = "/tmp/agent_smoke_result.json"

ENGINE_MSGS = {
    "CHIEF": "今天门店有什么要紧事？一句话说。",
    "MARKETING": "哪些会员最近该召回？列前几个就行。",
    "OPERATIONS": "给一条今天就能做的门店运营建议。",
    "CONCIERGE": "今天有会员生日或配镜周年吗？",
    "GOODS": "哪些商品低于安全库存？",
    "SERVICE": "最近有哪些售后单要跟？",
    "DATA": "昨天卖得怎么样？",
}
REDIRECT_CODES = ["CONTENT", "GEO", "WECHAT", "WXWORK", "TECH"]
UNAVAILABLE_CODES = ["FINANCE", "HR"]


def http(path, token, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers={
        "Authorization": "Bearer " + token,
        "Content-Type": "application/json"}, method="POST" if data else "GET")
    try:
        return json.load(urllib.request.urlopen(req, timeout=60))
    except urllib.error.HTTPError as e:
        try:
            return json.loads(e.read().decode("utf-8"))
        except Exception:
            return {"http_error": e.code}


def login():
    req = urllib.request.Request(
        BASE + "/merchant/api/app/login",
        data=json.dumps({"username": "li", "password": "123123"}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    return json.load(urllib.request.urlopen(req, timeout=30)).get("token", "")


def wait_task(tok, tid, max_s=150):
    t0 = time.time()
    while time.time() - t0 < max_s:
        d = http("/merchant/api/app/ai/agent/task/" + str(tid), tok)
        st = d.get("status")
        if st in ("COMPLETED", "FAILED", "CANCELLED"):
            return d
        time.sleep(6)
    return {"status": "TIMEOUT_150S", "taskId": tid}


def main():
    tok = login()
    print("token_len =", len(tok))
    results = []

    # 1) ENGINE 7 岗：真调模型
    for code, msg in ENGINE_MSGS.items():
        r = http("/merchant/api/app/ai/agent/chat", tok,
                 {"agentCode": code, "message": msg,
                  "clientMsgId": "smoke1118-" + code})
        tid = r.get("taskId")
        print("[%s] submit: success=%s taskId=%s" % (code, r.get("success"), tid), flush=True)
        if not tid:
            results.append({"code": code, "kind": "ENGINE", "ok": False,
                            "detail": json.dumps(r, ensure_ascii=False)[:300]})
            continue
        d = wait_task(tok, tid)
        ok = (d.get("status") == "COMPLETED" and (d.get("tokens") or 0) > 0
              and bool(d.get("answer")))
        results.append({"code": code, "kind": "ENGINE", "ok": ok,
                        "status": d.get("status"), "stopReason": d.get("stopReason"),
                        "tokens": d.get("tokens"), "elapsedMs": d.get("elapsedMs"),
                        "answerHead": (d.get("answer") or "")[:80],
                        "error": (d.get("error") or "")[:120]})
        print("[%s] done: status=%s tokens=%s ok=%s" % (
            code, d.get("status"), d.get("tokens"), ok), flush=True)
        time.sleep(4)

    # 2) ORDER：原有 /ai/text 第一段（预检出草稿卡，不建单）
    r = http("/merchant/api/app/ai/text", tok, {
        "message": "王芳 配 1.60折射率防蓝光镜片 左右各400度 钛合金方框镜架 1280元 自取"})
    draft = r.get("draft") or {}
    ok = bool(r.get("success")) and bool(draft.get("id") or draft.get("draftId"))
    results.append({"code": "ORDER", "kind": "ORDER", "ok": ok,
                    "detail": json.dumps(r, ensure_ascii=False)[:200]})
    print("[ORDER] /ai/text: success=%s draft=%s" % (
        r.get("success"), (draft.get("id") or draft.get("draftId"))), flush=True)

    # 3) REDIRECT 5 岗：必须不建任务（响应里没有 taskId）
    for code in REDIRECT_CODES:
        r = http("/merchant/api/app/ai/agent/chat", tok,
                 {"agentCode": code, "message": "测试",
                  "clientMsgId": "smoke1118-" + code})
        no_task = r.get("taskId") is None
        ok = no_task and not r.get("success")
        results.append({"code": code, "kind": "REDIRECT", "ok": ok,
                        "noTaskId": no_task,
                        "respHead": json.dumps(r, ensure_ascii=False)[:160]})
        print("[%s] redirect: ok=%s resp=%s" % (
            code, ok, json.dumps(r, ensure_ascii=False)[:120]), flush=True)

    # 4) UNAVAILABLE 2 岗：如实拒绝
    for code in UNAVAILABLE_CODES:
        r = http("/merchant/api/app/ai/agent/chat", tok,
                 {"agentCode": code, "message": "测试",
                  "clientMsgId": "smoke1118-" + code})
        ok = (r.get("taskId") is None and not r.get("success"))
        results.append({"code": code, "kind": "UNAVAILABLE", "ok": ok,
                        "respHead": json.dumps(r, ensure_ascii=False)[:160]})
        print("[%s] unavailable: ok=%s" % (code, ok), flush=True)

    passed = sum(1 for x in results if x["ok"])
    print("=== SUMMARY %d/%d passed ===" % (passed, len(results)))
    for x in results:
        print("  %-12s %-12s ok=%s %s" % (
            x["code"], x["kind"], x["ok"],
            ("tokens=%s %s" % (x.get("tokens"), x.get("status"))) if x["kind"] == "ENGINE" else ""))
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(results, f, ensure_ascii=False, indent=2)
    print("saved", OUT)


if __name__ == "__main__":
    main()
