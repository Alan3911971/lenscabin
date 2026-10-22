import hashlib
import shutil
import time

F = "/www/wwwroot/lenscabin.com/index.html"
ts = time.strftime("%Y%m%d-%H%M%S")
bak = f"{F}.bak-pimgv2-{ts}"
shutil.copy2(F, bak)

with open(F, encoding="utf-8") as fp:
    lines = fp.readlines()

old659 = lines[658].rstrip("\n")
old662 = lines[661].rstrip("\n")

assert "aspect-ratio:7/4" in old659, f"659 not 7/4: {old659[:80]}"
assert "padding:10px" in old662, f"662 not p10: {old662[:80]}"

lines[658] = old659.replace("aspect-ratio:7/4", "aspect-ratio:3/2") + "\n"
lines[661] = old662.replace("padding:10px", "padding:32px") + "\n"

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
