import json, subprocess, os
os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"

for plat in ["抖音", "小红书"]:
    p = subprocess.run(["yxer", "schema", "get", plat, "video"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=60)
    print(f"=== {plat} raw (first 1200) ===")
    print(p.stdout[:1200])
    print("ERR:", p.stderr[:300])
