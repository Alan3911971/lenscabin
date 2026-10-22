import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

VKEY = "yfb/t-69c90a4a0e74fcec4b0a406f/test_video.mp4"
CKEY = "yfb/t-69c90a4a0e74fcec4b0a406f/cover_real.png"

PAYLOADS = {
    "快手": {"platformAccountId": "69c92af5546bcc77c0b1bd7b", "form": {"formType": "task"}},
    "抖音": {"platformAccountId": "69c92aac398e5ae930132536", "form": {"formType": "task"}},
    "小红书": {"platformAccountId": "69c92b95398e5ae9301332b6", "form": {"formType": "task", "visibleType": 0}},
    "哔哩哔哩": {"platformAccountId": "69c92bbf1b69ccf11cfdf632", "form": {"formType": "task", "tags": [], "category": [], "createType": 1, "pubType": 1}},
    "头条号": {"platformAccountId": "69c92bfd398e5ae9301339bb", "form": {"formType": "task", "tags": [], "visibleType": 0, "pubType": 1}},
}

def build(platform, cfg):
    return {
        "action": "publish",
        "platforms": [platform],
        "publishType": "video",
        "publishChannel": "cloud",
        "publishArgs": {
            "accountForms": [{
                "platformAccountId": cfg["platformAccountId"],
                "video": {"key": VKEY, "duration": 10, "width": 1088, "height": 1920, "size": 12690700},
                "cover": {"key": CKEY, "width": 720, "height": 1280, "size": 9951},
                "coverKey": CKEY,
                "contentPublishForm": dict(cfg["form"], title="打工人护眼图鉴：别让眼睛加急报废", description="打工人护眼图鉴👓防蓝光眼镜真实体验分享。#防蓝光眼镜 #打工人护眼")
            }]
        }
    }

def run(args):
    p = subprocess.run(args, capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    return p.stdout, p.stderr

for platform, cfg in PAYLOADS.items():
    pf = f"/tmp/yxer_payload_{platform}.json"
    with open(pf, "w", encoding="utf-8") as f:
        json.dump(build(platform, cfg), f, ensure_ascii=False)
    out, err = run(["yxer", "validate", platform, "video", pf])
    text = out + err
    try:
        d = json.loads(text)
        if d.get("ok"):
            print(f"[{platform}] validate OK")
            o2, e2 = run(["yxer", "publish", "video", platform, pf, "--dry-run"])
            d2 = json.loads(o2 + e2)
            print(f"[{platform}] dry-run: {'OK' if d2.get('ok') else 'FAIL: ' + json.dumps(d2.get('error', d2), ensure_ascii=False)[:300]}")
        else:
            print(f"[{platform}] validate FAIL: {json.dumps(d.get('error', d), ensure_ascii=False)[:300]}")
    except Exception as e:
        print(f"[{platform}] parse err: {text[:300]}")
