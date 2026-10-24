#!/usr/bin/env python3
"""Unify merchant/ai/pipeline.html (AI 数字员工中心) to the SaaS theme tokens.

Problem: the org chart below "AI 总指挥" is built on an off-brand PURPLE accent
(#7c3aed) plus 8+ clashing saturated colors hardcoded inline, so the section
reads as an unfinished prototype even though the layout itself works. This
restyles it to the established convention used in mavis-office.html:
  "unify to accent (China red) + neutral steps, drop the rainbow".

Rules are CONTEXT-AWARE because the same colour pair can appear in different
roles (team icon / person avatar / status badge) needing different results.
Each rule asserts its expected hit count; misses are reported loudly.
"""
import pathlib, sys

F = pathlib.Path(r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\ai\pipeline.html")
# NOTE: operate on BYTES. Text mode would rewrite CRLF/LF; this repo's file is LF-only
# and must stay LF, otherwise every line shows up as changed in the diff.
raw = F.read_bytes()
src = raw.decode("utf-8")
orig = src

A_DIM, A_TXT, A_BD, A = "var(--accent-dim)", "var(--accent-text)", "var(--accent-border)", "var(--accent)"
S_DIM, S_TXT = "var(--success-dim)", "var(--success-text)"
W_DIM, W_TXT = "var(--warning-dim)", "var(--warning-text)"
D_DIM, D_TXT = "var(--danger-dim)", "var(--danger-text)"
I_DIM, I_TXT = "var(--info-dim)", "var(--info-text)"
INV = "var(--text-inv)"

RULES = []
def r(old, new, n=1): RULES.append((old, new, n))

# ---------- 1. Page chrome: purple page accent -> brand accent ----------
r("color:#7c3aed; background:#faf5ff; border:1px solid #e9d5ff;",
  f"color:{A_TXT}; background:{A_DIM}; border:1px solid {A_BD};")            # .leader-badge
r(".tab.active { color:#7c3aed; background:#faf5ff; border-bottom:2px solid #7c3aed; }",
  f".tab.active {{ color:{A_TXT}; background:{A_DIM}; border-bottom:2px solid {A}; }}")
r('background:#fce7f3;color:#db2777;"', f'background:{A_DIM};color:{A_TXT};"')  # tabbtn-workbench pink

# ---------- 2. Leader node + hierarchy connectors: purple -> brand accent ----------
r("background:linear-gradient(180deg,#faf5ff,var(--surface)); border:2px solid #7c3aed;",
  f"background:linear-gradient(180deg,{A_DIM},var(--surface)); border:2px solid {A};")
r("box-shadow:0 4px 16px rgba(124,58,237,0.14);", "box-shadow:0 4px 16px var(--accent-hover);")
r("border-radius:14px; background:#ede9fe; color:#7c3aed;",
  f"border-radius:14px; background:{A_DIM}; color:{A_TXT};")                  # leader avatar
r("font-weight:700; color:#fff; background:#7c3aed; padding:3px 12px;",
  f"font-weight:700; color:{INV}; background:{A}; padding:3px 12px;")         # leader flag
r("background:#c4b5fd", "background:" + A, 3)                                     # trunk / split / branch

# ---------- 3. Cards & interactive controls ----------
r("border-color:#d8b4fe; }", f"border-color:{A}; }}")                         # .team-card:hover
r(".tm-doing { font-size:11px; color:#4f46e5; background:#eef2ff;",
  f".tm-doing {{ font-size:11px; color:{I_TXT}; background:{I_DIM};")
r("color:#7c3aed; background:#f5f3ff; border:1px solid #ddd6fe;",
  f"color:{A_TXT}; background:{A_DIM}; border:1px solid {A_BD};")             # .bind-btn
r(".bind-btn:hover { background:#7c3aed; color:#fff; }",
  f".bind-btn:hover {{ background:{A}; color:{INV}; }}")
r("color:#ef4444; background:#fee2e2; border:none;", f"color:{D_TXT}; background:{D_DIM}; border:none;")
r("padding:6px 14px; border:none; background:#7c3aed; color:#fff;",
  f"padding:6px 14px; border:none; background:{A}; color:{INV};")                  # .enter-btn
r("color:#4f46e5; background:#eef2ff; padding:4px 10px;", f"color:{I_TXT}; background:{I_DIM}; padding:4px 10px;")
r("border:none; background:#7c3aed; color:#fff; font-size:13px; font-weight:600; padding:8px 20px;",
  f"border:none; background:{A}; color:{INV}; font-size:13px; font-weight:600; padding:8px 20px;")
r("font-weight:600; color:#16a34a; background:#dcfce7;", f"font-weight:600; color:{S_TXT}; background:{S_DIM};")
r("height:100%; background:#7c3aed; border-radius:5px;", f"height:100%; background:{A}; border-radius:5px;")
r(".pp-btn:hover { border-color:#d8b4fe; color:#7c3aed; }", f".pp-btn:hover {{ border-color:{A_BD}; color:{A_TXT}; }}")

# ---------- 4. Hardcoded neutral greys -> theme tokens (dark-mode safety) ----------
for old, new, n in [("#f1f1f3", "var(--border)", 6), ("#f5f5f7", "var(--line-soft)", 2),
                    ("#fafafb", "var(--surface-2)", 1), ("#e9e9ee", "var(--surface-3)", 1)]:
    r(old, new, n)

# ---------- 5. Org-group identity dots ----------
r('<span class="dot" style="background:#16a34a;"></span>', f'<span class="dot" style="background:{A};"></span>')
r('<span class="dot" style="background:#4f46e5;"></span>', '<span class="dot" style="background:var(--info);"></span>')

# ---------- 6. Team icons: rainbow -> unified brand accent (mavis-office convention) ----------
TEAM_ICONS = [
    ("📝", "background:#dcfce7;color:#16a34a;"),
    ("🎨", "background:#e0e7ff;color:#4f46e5;"),
    ("🔍", "background:#fef9c3;color:#ca8a04;"),
    ("📤", "background:#dbeafe;color:#3b82f6;"),
    ("🧾", "background:#e0e7ff;color:#4f46e5;"),
    ("📦", "background:#dbeafe;color:#3b82f6;"),
    ("🏬", "background:#fef3c7;color:#d97706;"),
    ("💬", "background:#fee2e2;color:#ef4444;"),
    ("📊", "background:#d1fae5;color:#059669;"),
    ("💰", "background:#fce7f3;color:#db2777;"),
]
for emo, style in TEAM_ICONS:
    r(f'<div class="team-icon" style="{style}">{emo}</div>',
      f'<div class="team-icon" style="background:{A_DIM};color:{A_TXT};">{emo}</div>')
# neutral tech icon + the two modal icons -> accent too
r('<div class="team-icon" style="background:var(--surface-2);color:var(--text-3);">⚙️</div>',
  f'<div class="team-icon" style="background:{A_DIM};color:{A_TXT};">⚙️</div>')
r('<div class="team-icon" id="mIcon" style="background:#dcfce7;color:#16a34a;">📝</div>',
  f'<div class="team-icon" id="mIcon" style="background:{A_DIM};color:{A_TXT};">📝</div>')
r('<div class="team-icon" id="bsIcon" style="background:#dcfce7;color:#16a34a;">💬</div>',
  f'<div class="team-icon" id="bsIcon" style="background:{A_DIM};color:{A_TXT};">💬</div>')

# ---------- 7. Person avatars: rainbow initials -> neutral step ----------
# explicit (anchored on the unique initial so identical colour pairs stay unambiguous)
for name, style in [("张","background:#dcfce7;color:#16a34a;"), ("李","background:#bbf7d0;color:#15803d;"),
                    ("王","background:#d1fae5;color:#0f766e;"), ("赵","background:#e0e7ff;color:#4f46e5;"),
                    ("钱","background:#c7d2fe;color:#3730a3;"), ("孙","background:#fef9c3;color:#ca8a04;"),
                    ("周","background:#dbeafe;color:#3b82f6;")]:
    r(f'<span class="tm-avatar" style="{style}">{name}</span>',
      f'<span class="tm-avatar" style="background:var(--surface-3);color:var(--text-2);">{name}</span>')

# ---------- 8. Status badges: keep SEMANTIC meaning, drop raw rainbow ----------
r('<span class="team-status" style="background:#dcfce7;color:#16a34a;">● 运作中</span>',
  f'<span class="team-status" style="background:{S_DIM};color:{S_TXT};">● 运作中</span>', 2)
r('<span class="team-status" style="background:#fef9c3;color:#ca8a04;">● 待处理 3 篇</span>',
  f'<span class="team-status" style="background:{W_DIM};color:{W_TXT};">● 待处理 3 篇</span>')
r('<span class="team-status" style="background:#e0e7ff;color:#4f46e5;">● 已绑定 6 平台</span>',
  f'<span class="team-status" style="background:{I_DIM};color:{I_TXT};">● 已绑定 6 平台</span>')
r('<span class="team-status" style="background:#f1f1f3;color:var(--text-3);">二期</span>',
  '<span class="team-status" style="background:var(--surface-2);color:var(--text-3);">二期</span>')

# ---------- 9. KPI stat tags: semantic families ----------
r('<span class="tag" style="background:#dcfce7;color:#16a34a;">本周</span>',
  f'<span class="tag" style="background:{S_DIM};color:{S_TXT};">本周</span>')
r('<span class="tag" style="background:#e0e7ff;color:#4f46e5;" id="st-plat-tag">平台</span>',
  f'<span class="tag" style="background:{I_DIM};color:{I_TXT};" id="st-plat-tag">平台</span>')
r('<span class="tag" style="background:#fef9c3;color:#ca8a04;">待生成/生成中</span>',
  f'<span class="tag" style="background:{W_DIM};color:{W_TXT};">待生成/生成中</span>')
r('<span class="tag" style="background:#fee2e2;color:#ef4444;" id="st-rev-tag">待审核</span>',
  f'<span class="tag" style="background:{D_DIM};color:{D_TXT};" id="st-rev-tag">待审核</span>')

# ---------- 10. Monitor tab (hidden, same defects) ----------
r("border-radius:20px;font-size:13px;cursor:pointer;background:#7c3aed;color:#fff;border-color:#7c3aed;",
  f"border-radius:20px;font-size:13px;cursor:pointer;background:{A};color:{INV};border-color:{A};")
r("padding:10px 12px;color:#16a34a;", f"padding:10px 12px;color:{S_TXT};", 3)
r("padding:10px 12px;color:#dc2626;", f"padding:10px 12px;color:{D_TXT};", 1)
r("padding:10px 12px;font-weight:600;color:#16a34a;", f"padding:10px 12px;font-weight:600;color:{S_TXT};", 2)
r("background:#dbeafe;color:#2563eb;padding:2px 8px;", f"background:{I_DIM};color:{I_TXT};padding:2px 8px;", 3)
r("background:#fef3c7;color:#d97706;padding:2px 8px;", f"background:{W_DIM};color:{W_TXT};padding:2px 8px;", 2)
r("font-size:12px;color:#16a34a;margin-top:8px;", f"font-size:12px;color:{S_TXT};margin-top:8px;", 2)

# ---------- apply ----------
miss = []
for old, new, n in RULES:
    if old is None or new is None:
        miss.append(("None rule", 0, n)); continue
    c = src.count(old)
    if c == 0:
        miss.append((old[:78], 0, n))
    elif c != n:
        src = src.replace(old, new)
        miss.append((old[:78], c, n))
    else:
        src = src.replace(old, new)

out = src.encode("utf-8")
F.write_bytes(out)
crlf_before, crlf_after = raw.count(b"\r\n"), out.count(b"\r\n")
print(f"applied rules from {len(RULES)} table rows")
print(f"bytes: {len(raw)} -> {len(out)}   CRLF: {crlf_before} -> {crlf_after}")
if miss:
    print(f"\n!! {len(miss)} COUNT MISMATCH(es):")
    for snippet, got, want in miss:
        print(f"   expected {want}, got {got}: {snippet!r}")
else:
    print("ALL strings matched their exact expected counts.")
