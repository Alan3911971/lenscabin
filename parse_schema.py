import json, sys
d = json.load(open("/tmp/schema_ks.json", encoding="utf-8"))
data = d["data"]
for item in data:
    print(item["path"], "|", item.get("type",""), "| req:", item.get("required", False))
