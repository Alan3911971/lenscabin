import json, subprocess, os

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
os.environ["HOME"] = "/root"

WANT = ["visibleType", "tags", "category", "createType", "pubType"]

def get_schema(platform):
    p = subprocess.run(["yxer", "schema", "get", platform, "video"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=120)
    try:
        return json.loads(p.stdout).get("data", {})
    except Exception:
        return {}

def find_props(obj, path=""):
    """递归找 properties 里 WANT 字段"""
    out = {}
    if isinstance(obj, dict):
        props = obj.get("properties")
        if isinstance(props, dict):
            for k, v in props.items():
                if k in WANT:
                    out[(path + "/" + k)] = v
                if isinstance(v, dict):
                    out.update(find_props(v, path + "/" + k))
        for k, v in obj.items():
            if k not in ("properties",) and isinstance(v, dict):
                out.update(find_props(v, path + "/" + k))
    return out

for platform in ["小红书", "哔哩哔哩", "头条号"]:
    schema = get_schema(platform)
    print(f"=== {platform} ===")
    found = find_props(schema)
    for k, v in sorted(found.items()):
        enum = v.get("enum") if isinstance(v, dict) else None
        default = v.get("default") if isinstance(v, dict) else None
        print(f"  {k}: enum={enum} default={default} type={v.get('type') if isinstance(v,dict) else ''}")
