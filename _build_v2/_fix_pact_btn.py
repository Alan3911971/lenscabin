import hashlib
import shutil
import time

F = "/www/wwwroot/lenscabin.com/index.html"
ts = time.strftime("%Y%m%d-%H%M%S")
bak = f"{F}.bak-pact-{ts}"
shutil.copy2(F, bak)

with open(F, encoding="utf-8") as fp:
    lines = fp.readlines()

# ── 1) 结构：放开 hidden 的 btn-buy-now，并用 .pactrow 包裹 buy + buy-now ──
targets = [i for i, l in enumerate(lines) if "btn-buy-now" in l and "hidden" in l]
assert len(targets) == 1, f"btn-buy-now hidden 行数异常: {len(targets)}"
i = targets[0]
buy_line = lines[i - 1]
assert "btn-add-cart" in buy_line, f"上一行不是加入购物车按钮: {buy_line[:80]}"
indent = buy_line[: len(buy_line) - len(buy_line.lstrip())]
lines[i] = lines[i].replace('" hidden>', '">')  # 去掉 hidden
lines.insert(i - 1, indent + "'<div class=\"pactrow\">' +\n")
lines.insert(i + 2, indent + "'</div>' +\n")

# ── 2) CSS：重排为两行布局（AI试戴黑填充占满 / 购物车描边+立即购买红填充等宽）──
starts = [j for j, l in enumerate(lines) if l.startswith(".pcard .pact{")]
assert len(starts) == 1, f".pcard .pact CSS 行数异常: {len(starts)}"
s = starts[0]
e = None
for j in range(s, len(lines)):
    if lines[j].rstrip().startswith(".pcard .pact .buy:hover"):
        e = j
        break
assert e is not None, "未找到 .pcard .pact .buy:hover 结束行"

new_css = [
    ".pcard .pact{display:flex;flex-direction:column;gap:8px}\n",
    ".pcard .pact .ai{display:block;width:100%;background:var(--ink);color:#fff;border:none;border-radius:var(--r-btn-xs);\n",
    "  font-size:12.5px;font-weight:650;padding:8px 0;text-align:center;white-space:nowrap;transition:.2s}\n",
    ".pcard .pact .ai:hover{background:#333;color:#fff}\n",
    ".pcard .pact .pactrow{display:flex;gap:8px}\n",
    ".pcard .pact .pactrow .buy{flex:1;background:#fff;color:var(--ink);border:1px solid var(--line);border-radius:var(--r-btn-xs);\n",
    "  font-size:12.5px;font-weight:650;padding:8px 0;cursor:pointer;transition:.2s;font-family:inherit}\n",
    ".pcard .pact .pactrow .buy:hover{border-color:var(--ink)}\n",
    ".pcard .pact .pactrow .btn-buy-now{flex:1;background:var(--accent);color:#fff;border:none;border-radius:var(--r-btn-xs);\n",
    "  font-size:12.5px;font-weight:650;padding:8px 0;cursor:pointer;transition:.2s;font-family:inherit}\n",
    ".pcard .pact .pactrow .btn-buy-now:hover{background:#9c2b24}\n",
]
lines[s : e + 1] = new_css

with open(F, "w", encoding="utf-8") as fp:
    fp.writelines(lines)

with open(F, "rb") as fp:
    md5 = hashlib.md5(fp.read()).hexdigest()

print(f"BAK={bak}")
print(f"MD5={md5}")
print(f"STRUCT: btn-buy-now hidden removed, pactrow wrapped (line ~{i + 1})")
print(f"CSS: .pcard .pact rewritten at line {s + 1}")
