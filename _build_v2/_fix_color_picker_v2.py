# -*- coding: utf-8 -*-
"""
首页商品卡颜色选择 v2：修「色点与上方材质·颜色文字重复且不一致」
- .pmeta 只保留材质（颜色改由色板表达，避免与固定 4 色板冲突）
- 色点行右侧显示当前选中色名（随点击更新）
"""
import io, shutil, sys, time

TS = time.strftime('%Y%m%d-%H%M%S')
P = '/www/wwwroot/lenscabin.com/index.html'

subs = []

# 1) meta 只保留材质
subs.append((
    """    var metaParts = [];
    if (material) metaParts.push(material);
    if (color) metaParts.push(color);""",
    """    var metaParts = [];
    if (material) metaParts.push(material);
    // 颜色【不再】写进 meta 文字：下方有固定 4 色板可点选，若文字写商品真实颜色
    // （如"粉白"）而色板默认选中"黑色"，会出现文字与选中态互相矛盾的双重信息。""",
    1))

# 2) 色点行加选中色名
subs.append((
    """    var colorsHtml = '<div class="pcolors">' + PICK_COLORS.map(function(c, i) {
      return '<span class="cdot' + (i === 0 ? ' on' : '') + '" data-color="' + c[0] +
             '" title="' + c[1] + '" style="background:' + c[0] + '"></span>';
    }).join('') + '</div>';""",
    """    var colorsHtml = '<div class="pcolors">' + PICK_COLORS.map(function(c, i) {
      return '<span class="cdot' + (i === 0 ? ' on' : '') + '" data-color="' + c[0] +
             '" data-cname="' + c[1] + '" title="' + c[1] + '" style="background:' + c[0] + '"></span>';
    }).join('') + '<span class="cname">' + PICK_COLORS[0][1] + '</span></div>';""",
    1))

# 3) CSS 加色名样式
subs.append((
    """.pcard .pcolors .cdot.on{border-color:#1a1a1a}""",
    """.pcard .pcolors .cdot.on{border-color:#1a1a1a}
.pcard .pcolors .cname{font-size:11px;color:var(--ink3);margin-left:2px;letter-spacing:.3px}""",
    1))

# 4) 点击时更新色名
subs.append((
    """        dot.classList.add('on');
        return;""",
    """        dot.classList.add('on');
        var nm = box ? box.querySelector('.cname') : null;
        if (nm) nm.textContent = dot.getAttribute('data-cname') || '';
        return;""",
    1))

with io.open(P, 'r', encoding='utf-8', errors='replace') as f:
    src = f.read()

for i, (old, new, exp) in enumerate(subs):
    cnt = src.count(old)
    if cnt != exp:
        print('ABORT #%d expect=%d actual=%d' % (i, exp, cnt))
        sys.exit(1)
print('PRECHECK OK (%d 处)' % len(subs))

shutil.copy2(P, P + '.bak-colorpick2-' + TS)
for old, new, exp in subs:
    src = src.replace(old, new)
with io.open(P, 'w', encoding='utf-8', newline='') as f:
    f.write(src)
print('APPLIED, backup=index.html.bak-colorpick2-%s' % TS)
