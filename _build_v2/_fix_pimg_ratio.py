import hashlib
import shutil
import time

F = "/www/wwwroot/lenscabin.com/index.html"
ts = time.strftime("%Y%m%d-%H%M%S")
bak = f"{F}.bak-pimg-{ts}"
shutil.copy2(F, bak)

with open(F, encoding="utf-8") as fp:
    lines = fp.readlines()

# 行号从 1 开始，列表索引从 0 开始
# 659: .pcard .pimg{...aspect-ratio:1;...}
# 662: .pcard .pimg img{...padding:14px;...}
old659 = lines[658].rstrip("\n")
old662 = lines[661].rstrip("\n")

assert ".pcard .pimg{" in old659 and "aspect-ratio:1" in old659, f"line659 mismatch: {old659[:100]}"
assert ".pcard .pimg img{" in old662 and "padding:14px" in old662, f"line662 mismatch: {old662[:100]}"

lines[658] = old659.replace("aspect-ratio:1", "aspect-ratio:7/4") + "\n"
lines[661] = old662.replace("padding:14px", "padding:10px") + "\n"

with open(F, "w", encoding="utf-8") as fp:
    fp.writelines(lines)

with open(F, "rb") as fp:
    md5 = hashlib.md5(fp.read()).hexdigest()

print(f"BAK={bak}")
print(f"MD5={md5}")
print(f"L659 BEFORE: {old659[:90]}")
print(f"L659 AFTER : {lines[658].rstrip()[:90]}")
print(f"L662 BEFORE: {old662[:90]}")
print(f"L662 AFTER : {lines[661].rstrip()[:90]}")
