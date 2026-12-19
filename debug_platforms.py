import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

for platform in ["小红书", "哔哩哔哩", "头条号"]:
    pf = f"/tmp/yxer_payload_{platform}.json"
    p = subprocess.run(["yxer", "validate", platform, "video", pf], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    print(f"=== {platform} rc={p.returncode} ===")
    print("STDOUT:", p.stdout[:800])
    print("STDERR:", p.stderr[:800])
