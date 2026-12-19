#!/usr/bin/env python3
"""Extract every inline <script> block from an HTML template and syntax-check it with node.
Replaces a whole script from failing silently at runtime (the earlier pie-chart lessons)."""
import re, pathlib, subprocess, tempfile, sys, os

p = pathlib.Path(sys.argv[1])
html = p.read_text(encoding="utf-8")
blocks = re.findall(r"<script\b[^>]*>(.*?)</script>", html, re.S)
print(f"{len(blocks)} <script> block(s) in {p.name}")

node = r"C:\Users\Administrator\.workbuddy\binaries\node\versions\22.22.2-6\node.exe"
bad = 0
for i, b in enumerate(blocks):
    stripped = b.strip()
    if not stripped:
        continue
    # skip blocks that are pure JSON/fragment wrappers like th:inline commented bodies
    f = tempfile.NamedTemporaryFile("w", suffix=".js", delete=False, encoding="utf-8")
    f.write(stripped); f.close()
    r = subprocess.run([node, "--check", f.name], capture_output=True, text=True, encoding="utf-8", errors="replace")
    status = "OK" if r.returncode == 0 else "SYNTAX ERROR"
    print(f"  block {i}: {status}  ({len(stripped)} chars)")
    if r.returncode != 0:
        bad += 1
        print("     " + (r.stderr or "").strip().replace("\n", "\n     ")[:600])
    os.unlink(f.name)
print("RESULT:", "all blocks parse" if bad == 0 else f"{bad} block(s) FAIL")
sys.exit(1 if bad else 0)
