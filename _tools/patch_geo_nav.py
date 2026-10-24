# -*- coding: utf-8 -*-
"""AI 中心导航统一补齐「GEO」入口。
现状：只有 monitor.html 有（且用了硬编码紫 #7c3aed），其余页面都没有
      -> 用户从监测页跳到创作流水线就"找不到 GEO"。
处理：8 个页面按各自导航结构插入同一套入口；颜色改用主题令牌。
二进制读写，保住 LF 行尾。
"""
import pathlib

ROOT = pathlib.Path(r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main"
                    r"\resources\templates\merchant\ai")

SIDEBAR_A = ('<div style="background:var(--surface);border:1px solid var(--border);border-radius:12px;'
             'display:flex;flex-direction:column;align-items:center;padding:16px 0;gap:18px;">')
SIDEBAR_B = '<div class="sidebar">'

# 三种结构各自的 GEO 项
ITEM_A = (
    '            <div onclick="location.href=\'/merchant/ai/geo\'" style="display:flex;flex-direction:column;align-items:center;gap:4px;cursor:pointer;">\n'
    '                <div style="width:36px;height:36px;border-radius:8px;color:var(--accent-text);display:flex;align-items:center;justify-content:center;font-size:16px;">\U0001F310</div>\n'
    '                <span style="font-size:11px;color:var(--accent-text);">GEO</span>\n'
    '            </div>'
)
# monitor 里那条旧 GEO（硬编码紫），要整块替换掉
ITEM_A_OLD_START = '            <div onclick="location.href=\'/merchant/ai/geo\'" style="display:flex;flex-direction:column;align-items:center;gap:4px;cursor:pointer;">'
ITEM_A_OLD_END = '</div>\n        </div>'

ITEM_B = (
    '            <div class="item" onclick="location.href=\'/merchant/ai/geo\'">\n'
    '                <div class="icon">\U0001F310</div><span class="label">GEO</span>\n'
    '            </div>'
)

ITEM_C = (
    '<a href="/merchant/ai/geo" style="display:flex;flex-direction:column;align-items:center;'
    'justify-content:center;width:80px;height:44px;border-radius:8px;text-decoration:none;'
    'color:var(--text-3);font-size:11px;gap:2px;cursor:pointer;" '
    "onmouseover=\"this.style.background='var(--surface-2)';this.style.color='var(--accent-text)'\" "
    "onmouseout=\"this.style.background='transparent';this.style.color='var(--text-3)'\">"
    '<span style="font-size:17px;">\U0001F310</span>GEO</a>'
)


def matching_close(s, pos):
    """pos 指向 '<div ...>' 起始，返回其配对 '</div>' 起始下标"""
    depth = 0
    j = pos
    nxt_open = s.find('<div', j)
    nxt_close = s.find('</div>', j)
    guard = 0
    while True:
        guard += 1
        if guard > 100000:
            return -1
        if nxt_open != -1 and (nxt_close == -1 or nxt_open < nxt_close):
            depth += 1
            j = nxt_open + 4
        else:
            if nxt_close == -1:
                return -1
            depth -= 1
            if depth == 0:
                return nxt_close
            j = nxt_close + 6
        nxt_open = s.find('<div', j)
        nxt_close = s.find('</div>', j)


def add_or_replace(path, container_marker, item_html, replace_existing=False):
    raw = path.read_bytes()
    s = raw.decode("utf-8")
    # 注意：必须区分「导航项」和 JS 里的 location.href = '/merchant/ai/geo'（带空格），
    # 否则 pipeline.html 会被误判成已有而跳过。
    has_nav = s.count("location.href='/merchant/ai/geo'") > 0
    if has_nav and replace_existing:
        i = s.index(ITEM_A_OLD_START)
        end = matching_close(s, i) + len("</div>")
        s = s[:i] + item_html + s[end:]
    elif has_nav:
        print(f"  {path.name}: 已有 GEO 导航，跳过")
        return
    else:
        ci = s.index(container_marker)
        close = matching_close(s, ci)
        line_start = s.rfind("\n", 0, close) + 1
        indent_close = s[line_start:close]
        # 丢掉插入点已有的缩进（否则首行会多出 8 个空格）
        s = s[:line_start] + item_html + "\n" + indent_close + s[close:]
    path.write_bytes(s.encode("utf-8"))
    new = path.read_bytes()
    crlf = new.count(b"\r\n")
    lf = new.count(b"\n") - crlf
    hits = new.count(b"merchant/ai/geo")
    print(f"  {path.name}: OK  {len(raw)}->{len(new)}  CRLF={crlf} LF={lf} geo={hits}")


print("== A 类：inline 竖排导航 ==")
for name in ("pipeline.html", "member.html"):
    add_or_replace(ROOT / name, SIDEBAR_A, ITEM_A)
print("  monitor.html: 替换旧硬编码紫")
add_or_replace(ROOT / "monitor.html", SIDEBAR_A, ITEM_A, replace_existing=True)

print("== B 类：.sidebar .item ==")
for name in ("automation.html", "config.html", "distribute.html", "launch.html"):
    add_or_replace(ROOT / name, SIDEBAR_B, ITEM_B)

print("== C 类：workbench 顶部横向导航 ==")
p = ROOT / "workbench.html"
raw = p.read_bytes()
s = raw.decode("utf-8")
if "merchant/ai/geo" in s:
    print("  workbench.html: 已有 GEO，跳过")
else:
    i = s.index('<a href="/merchant/ai/launch"')
    j = s.index("</a>", i) + 4
    line_start = s.rfind("\n", 0, i) + 1
    indent = s[line_start:i]
    s = s[:j] + "\n" + indent + ITEM_C + s[j:]
    p.write_bytes(s.encode("utf-8"))
    new = p.read_bytes()
    print(f"  workbench.html: OK {len(raw)}->{len(new)} CRLF={new.count(b'\r\n')} "
          f"LF={new.count(b'\n')-new.count(b'\r\n')}")
