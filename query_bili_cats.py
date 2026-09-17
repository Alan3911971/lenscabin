import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

acc = "69c92bbf1b69ccf11cfdf632"  # B站 Alan小丸子
p = subprocess.run(["yxer", "query", "categories", acc, "--json"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
out = p.stdout + p.stderr
print(out[:2500])
