import glob
import json
import re

out = {}


def grab(path):
    s = open(path, encoding="utf-8-sig", errors="ignore").read()
    return sorted(set(re.findall(r"@\{/(?:merchant|admin)/([A-Za-z0-9_\-/]+)", s)))


# 侧边栏路由
merc = set(grab("mod-merchant/src/main/resources/templates/merchant/layout.html"))
adm = set(grab("mod-admin/src/main/resources/templates/admin/layout.html"))

# 补充：从控制器映射里取真实 GET 路径（侧边栏只覆盖一小部分）
for mod, tag, prefix in (("mod-merchant", "merchant", "merchant"),
                         ("mod-admin", "admin", "admin")):
    paths = adm if tag == "admin" else merc
    for f in glob.glob(f"{mod}/src/main/java/**/*.java", recursive=True):
        if not f.endswith("Controller.java"):
            continue
        src = open(f, encoding="utf-8", errors="ignore").read()
        cls = re.search(r'@RequestMapping\("([^"]+)"\)', src)
        base = cls.group(1) if cls else ""
        for m in re.finditer(r'@GetMapping\(\s*(?:\{)?\s*"([^"]+)"', src):
            p = m.group(1)
            full = (base + p).lstrip("/")
            full = full[len(prefix):].lstrip("/") if full.startswith(prefix) else full
            if full and "{" not in full and "*" not in full:
                paths.add(full)

out["merchant"] = sorted(merc)
out["admin"] = sorted(adm)
json.dump(out, open("_build_v2/_routes.json", "w", encoding="utf-8"), ensure_ascii=False)
print("merchant", len(out["merchant"]), "admin", len(out["admin"]))
