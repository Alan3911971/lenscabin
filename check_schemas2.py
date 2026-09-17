import json, subprocess, os
os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"

def run(args):
    p = subprocess.run(args, capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=60)
    return p.stdout[:800]

print("=== schema help ===")
print(run(["yxer", "schema", "--help"]))
print("=== schema get help ===")
print(run(["yxer", "schema", "get", "--help"]))
