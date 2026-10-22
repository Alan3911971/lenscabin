import hashlib
import shutil
import time

F = "/www/wwwroot/lenscabin.com/index.html"
ts = time.strftime("%Y%m%d-%H%M%S")
bak = f"{F}.bak-meta-{ts}"
shutil.copy2(F, bak)

with open(F, encoding="utf-8") as fp:
    lines = fp.readlines()

# ── 1) productCard 内加 material/color 提取（接口字段 material / color，空值省略）──
idx = [i for i, l in enumerate(lines) if "var brand = p.brand" in l]
assert len(idx) == 1, f"brand 锚点不唯一: {len(idx)}"
i = idx[0]
meta_code = (
    "    // 2026-10-22 商品卡加材质/颜色：接口字段 material / color，\n"
    "    // 部分商品 color 为空（12 个商品里约 8 个空），空则省略该项，两者皆空不渲染\n"
    "    var material = p.material || '';\n"
    "    var color = p.color || '';\n"
    "    var metaParts = [];\n"
    "    if (material) metaParts.push(material);\n"
    "    if (color) metaParts.push(color);\n"
    "    var metaHtml = metaParts.length\n"
    "      ? '<div class=\"pmeta\">' + esc(metaParts.join(' · ')) + '</div>'\n"
    "      : '';\n"
)
lines[i + 1 : i + 1] = meta_code.splitlines(keepends=True)

# ── 2) pname 后插入 metaHtml ──
idx2 = [j for j, l in enumerate(lines) if "'<div class=\"pname\">' + esc(p.name)" in l]
assert len(idx2) == 1, f"pname 锚点不唯一: {len(idx2)}"
j = idx2[0]
ind = lines[j][: len(lines[j]) - len(lines[j].lstrip())]
lines.insert(j + 1, ind + "metaHtml +\n")

# ── 3) CSS 加 .pmeta ──
idx3 = [k for k, l in enumerate(lines) if l.startswith(".pcard .pname{")]
assert len(idx3) == 1, f"pname CSS 锚点不唯一: {len(idx3)}"
k = idx3[0]
e = k
while "}" not in lines[e]:
    e += 1
lines.insert(
    e + 1,
    ".pcard .pmeta{font-size:11.5px;color:var(--ink3);margin:0 0 8px;letter-spacing:.3px}\n",
)

with open(F, "w", encoding="utf-8") as fp:
    fp.writelines(lines)

with open(F, "rb") as fp:
    md5 = hashlib.md5(fp.read()).hexdigest()

print(f"BAK={bak}")
print(f"MD5={md5}")
print(f"META code inserted after line {i + 1}")
print(f"metaHtml inserted after pname line {j + 1}")
print(f"CSS .pmeta inserted after line {e + 1}")
