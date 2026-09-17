import json, subprocess, os
os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"

def get_schema(platform, ptype="video"):
    p = subprocess.run(["yxer", "schema", "get", platform, ptype, "--json"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=os.environ.copy(), timeout=60)
    try:
        d = json.loads(p.stdout)
        if not d.get("ok"):
            return ["ERR " + str(d)[:300]]
        data = d.get("data", {})
        if isinstance(data, str):
            return ["STR " + data[:300]]
        req = []
        for f in data.get("flatFields", []):
            if f.get("required"):
                req.append(f["path"])
        return req
    except Exception as e:
        return ["ERR " + str(e) + " | " + p.stdout[:200]]

for plat in ["快手", "抖音", "小红书", "哔哩哔哩", "头条号"]:
    req = get_schema(plat)
    print(f"=== {plat} required ===")
    for r in req:
        print("  ", r)
