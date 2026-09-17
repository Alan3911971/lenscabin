import json
d = json.load(open("/tmp/schema_ks.json", encoding="utf-8"))
data = d["data"]
print("=== required ===")
for f in data["required"]:
    print(f)
print("=== fields ===")
for k, v in data["fields"].items():
    print(k, "->", json.dumps(v, ensure_ascii=False)[:150])
