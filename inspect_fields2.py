import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

def get_schema(platform):
    p = subprocess.run(["yxer", "schema", "get", platform, "video"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    return json.loads(p.stdout).get("data", {})

for platform in ["小红书", "哔哩哔哩", "头条号"]:
    bf = get_schema(platform).get("businessFields", {})
    print(f"=== {platform} businessFields top keys ===")
    print(list(bf.keys()))
    for k in ["visibleType", "createType", "pubType", "category", "tags", "video", "cover", "formType", "title", "description"]:
        if k in bf:
            v = bf[k]
            print(f"  {k}: required={v.get('required')} type={v.get('type')} enum={v.get('enum')} default={v.get('default')}")
