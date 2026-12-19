# -*- coding: utf-8 -*-
"""把页面 <style> 里的纯白背景换成语义变量，让夜间模式不成白块。

- 容器 / 卡片 / 气泡 / 输入框 -> var(--surface)（输入框另有 theme.css 精确覆盖）
- 白名单（必须保持纯白）：二维码底、签名板、打印纸面

做法：先把白名单选择器块里的白色值换成占位符保护，再对整段做全局替换，
      最后把占位符还原。避免用块正则重组 CSS 结构。
幂等：替换后不再匹配，可重复执行。
"""
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASES = [
    os.path.join(ROOT, "mod-merchant/src/main/resources/templates"),
    os.path.join(ROOT, "mod-admin/src/main/resources/templates"),
]
KEEP_WHITE = ("qrcode", "sig-wrap", "print-sheet")
SKIP_FILES = ("admin/print/editor.html",)

WHITE = r"(?:#fff\b|#ffffff\b|white\b|rgb\(\s*255\s*,\s*255\s*,\s*255\s*\))"
BG_RE = re.compile(r"(background(?:-color)?\s*:\s*)" + WHITE, re.I)
STYLE_RE = re.compile(r"(<style[^>]*>)(.*?)(</style>)", re.S)
SEL_RE = re.compile(r"([^{}\n]{1,300})\{([^{}]*)\}")

PH = "__LC_KEEP_WHITE__"


def protect(css):
    def rep(m):
        sel, body = m.group(1), m.group(2)
        if any(k in sel.lower() for k in KEEP_WHITE):
            return sel + "{" + BG_RE.sub(lambda x: x.group(1) + PH, body) + "}"
        return m.group(0)

    return SEL_RE.sub(rep, css)


def fix(css):
    css = protect(css)
    n = len(BG_RE.findall(css))
    css = BG_RE.sub(lambda m: m.group(1) + "var(--surface)", css)
    css = css.replace(PH, "#fff")
    return css, n


def main():
    total = 0
    files = 0
    for base in BASES:
        for r, _, fs in os.walk(base):
            for f in fs:
                if not f.endswith(".html"):
                    continue
                p = os.path.join(r, f)
                rel = os.path.relpath(p, ROOT).replace("\\", "/")
                if any(rel.endswith(x) for x in SKIP_FILES):
                    continue
                s = open(p, encoding="utf-8").read()
                if "<style" not in s:
                    continue
                cnt = [0]

                def repl(m):
                    css, k = fix(m.group(2))
                    cnt[0] += k
                    return m.group(1) + css + m.group(3)

                s2 = STYLE_RE.sub(repl, s)
                if cnt[0]:
                    open(p, "w", encoding="utf-8", newline="\n").write(s2)
                    total += cnt[0]
                    files += 1
    print("替换纯白背景 %d 处，涉及 %d 页" % (total, files))


if __name__ == "__main__":
    main()
