import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

PLATFORMS = {
    "快手": "69c92af5546bcc77c0b1bd7b",
    "抖音": "69c92aac398e5ae930132536",
    "小红书": "69c92b95398e5ae9301332b6",
    "哔哩哔哩": "69c92bbf1b69ccf11cfdf632",
    "头条号": "69c92bfd398e5ae9301339bb",
}

def run(args):
    p = subprocess.run(args, capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    try:
        return json.loads(p.stdout)
    except Exception:
        return {"raw": p.stdout[:500]}

def build_payload(platform, account_id, video_key, cover_key):
    return {
        "action": "publish",
        "platforms": [platform],
        "publishType": "video",
        "publishChannel": "cloud",
        "publishArgs": {
            "accountForms": [{
                "platformAccountId": account_id,
                "video": {"key": video_key, "duration": 10, "width": 1088, "height": 1920, "size": 12690700},
                "cover": {"key": cover_key, "width": 720, "height": 1280, "size": 9951},
                "coverKey": cover_key,
                "contentPublishForm": {
                    "formType": "task",
                    "title": "打工人护眼图鉴：别让眼睛加急报废",
                    "description": "打工人护眼图鉴👓别让眼睛加急报废！防蓝光眼镜真实体验分享。#防蓝光眼镜 #打工人护眼"
                }
            }]
        }
    }

VKEY = "yfb/t-69c90a4a0e74fcec4b0a406f/test_video.mp4"
CKEY = "yfb/t-69c90a4a0e74fcec4b0a406f/cover_real.png"

for platform, acc in PLATFORMS.items():
    payload_file = f"/tmp/yxer_payload_{platform}.json"
    with open(payload_file, "w", encoding="utf-8") as f:
        json.dump(build_payload(platform, acc, VKEY, CKEY), f, ensure_ascii=False)
    # validate
    r = run(["yxer", "validate", platform, "video", payload_file])
    if r.get("ok"):
        print(f"[{platform}] validate OK -> dry-run")
        dr = run(["yxer", "publish", "video", platform, payload_file, "--dry-run"])
        if dr.get("ok"):
            print(f"[{platform}] dry-run OK")
        else:
            print(f"[{platform}] dry-run FAIL: {json.dumps(dr.get('error', dr), ensure_ascii=False)[:400]}")
    else:
        print(f"[{platform}] validate FAIL: {json.dumps(r.get('error', r), ensure_ascii=False)[:400]}")
