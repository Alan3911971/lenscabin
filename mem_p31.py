# -*- coding: utf-8 -*-
import io, json
p = r"D:\workspace-java\lenscabin-platform\shared-memory.json"
mem = json.load(io.open(p, "r", encoding="utf-8"))
if "kiosk_tryon" in mem and isinstance(mem["kiosk_tryon"], dict):
    mem["kiosk_tryon"]["generateTimeout75s"] = "Promise.race 75s 超时兜底, 微信X5长请求挂起不再无限转圈 (P31)"
else:
    mem["kiosk_tryon"] = {"generateTimeout75s": "Promise.race 75s 超时兜底 (P31)"}
json.dump(mem, io.open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("MEM_OK keys:", len(mem))
