import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

def get_schema(platform):
    p = subprocess.run(["yxer", "schema", "get", platform, "video"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    return json.loads(p.stdout).get("data", {})

schema = get_schema("小红书")
# 打印 businessFields 的顶层键
bf = schema.get("businessFields", {})
print("TOP KEYS:", list(bf.keys())[:30])
# 找 contentPublishForm 位置
def find_key(obj, key, path=""):
    hits = []
    if isinstance(obj, dict):
        for k, v in obj.items():
            if k == key:
                hits.append((path + "/" + k, v))
            hits += find_key(v, key, path + "/" + k)
    elif isinstance(obj, list):
        for i, v in enumerate(obj):
            hits += find_key(v, key, f"{path}[{i}]")
    return hits

hits = find_key(bf, "contentPublishForm")
for path, v in hits[:3]:
    print("FOUND at", path)
    print(json.dumps(v, ensure_ascii=False, indent=1)[:3000])
