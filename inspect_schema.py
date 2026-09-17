import json
d = json.load(open("/tmp/schema_ks.json", encoding="utf-8"))
data = d["data"]
print("type:", type(data).__name__)
if isinstance(data, dict):
    print("keys:", list(data.keys()))
    for k, v in data.items():
        print("---", k, ":", type(v).__name__, len(v) if hasattr(v, "__len__") else "")
elif isinstance(data, list):
    for item in data[:3]:
        print(item)
