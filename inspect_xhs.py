import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

def get_schema(platform):
    p = subprocess.run(["yxer", "schema", "get", platform, "video"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    return json.loads(p.stdout).get("data", {})

# 小红书 contentPublishForm 定义
schema = get_schema("小红书")
bf = schema.get("businessFields", {})
acf = bf.get("accountForms", {}).get("items", {}).get("properties", {}).get("contentPublishForm", {})
print("=== 小红书 contentPublishForm.properties ===")
print(json.dumps(acf.get("properties", {}), ensure_ascii=False, indent=1)[:4000])
