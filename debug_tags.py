import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

for platform in ["哔哩哔哩", "头条号"]:
    pf = f"/tmp/yxer_payload_{platform}.json"
    p = subprocess.run(["yxer", "validate", platform, "video", pf], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    d = json.loads(p.stdout + p.stderr)
    print(f"=== {platform} details ===")
    print(json.dumps(d.get("error", {}), ensure_ascii=False, indent=1)[:1200])
