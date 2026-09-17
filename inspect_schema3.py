import json
d = json.load(open("/tmp/schema_ks.json", encoding="utf-8"))
data = d["data"]
print("=== recommendedResponse ===")
print(data["recommendedResponse"])
print("=== flatFields (first 30) ===")
for f in data["flatFields"][:30]:
    print(json.dumps(f, ensure_ascii=False))
