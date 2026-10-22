import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

p = subprocess.run(["yxer", "query", "categories", "--help"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=60)
print("HELP:", p.stdout[:600])
