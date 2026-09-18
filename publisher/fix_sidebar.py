# -*- coding: utf-8 -*-
import io, re
p = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\layout.html'
s = io.open(p, encoding='utf-8').read()

old_block = """                <div class="menu-group">
                    <button type="button" class="menu-toggle"><span><i class="fas fa-robot me-2"></i>数字员工中心</span><i class="fas fa-chevron-down"></i></button>
                    <div class="menu-sub">
                        <a class="nav-link" th:href="@{/merchant/agent-workbench}"><i class="fas fa-comments me-2"></i><span>Agent对话工作台</span></a>
                        <a class="nav-link" th:href="@{/merchant/erp/agent}"><i class="fas fa-robot me-2"></i><span>Agent状态</span></a>
                        <a class="nav-link" th:href="@{/merchant/wechat}"><i class="fas fa-weixin me-2"></i><span>微信</span></a>
                        <a class="nav-link" th:href="@{/merchant/voice-calls}"><i class="fas fa-phone me-2"></i><span>外呼</span></a>
                        <a class="nav-link" th:href="@{/merchant/distributes}"><i class="fas fa-sitemap me-2"></i><span>分发管理</span></a>
                    </div>
                </div>"""

new_block = """                <div class="menu-group">
                    <button type="button" class="menu-toggle"><span><i class="fas fa-robot me-2"></i>数字员工中心</span><i class="fas fa-chevron-down"></i></button>
                    <div class="menu-sub">
                        <a class="nav-link" th:href="@{/merchant/ai/workbench}"><i class="fas fa-th me-2"></i><span>AI 工作台</span></a>
                        <a class="nav-link" th:href="@{/merchant/ai/pipeline}"><i class="fas fa-route me-2"></i><span>AI 内容流水线</span></a>
                        <a class="nav-link" th:href="@{/merchant/ai/drafts}"><i class="fas fa-folder-open me-2"></i><span>AI 草稿箱</span></a>
                    </div>
                </div>"""

n = s.count(old_block)
print('BLOCK_MATCH:', n)
if n >= 1:
    s = s.replace(old_block, new_block)
    io.open(p, 'w', encoding='utf-8', newline='').write(s)
    print('REPLACED')
else:
    # 容错：按行定位替换
    lines = s.split('\n')
    out = []
    skip = 0
    for i, ln in enumerate(lines):
        if skip > 0:
            skip -= 1
            continue
        if '数字员工中心' in ln and 'menu-toggle' in ln:
            out.append(ln)
            skip = 0
            # 找 menu-sub 结束
            j = i + 1
            depth = 0
            found_sub = False
            while j < len(lines):
                out.append(lines[j])
                if 'menu-sub' in lines[j]:
                    found_sub = True
                if found_sub and lines[j].strip() == '</div>' and depth == 0 and 'menu-sub' in lines[j-1]:
                    depth += 1
                if found_sub:
                    depth += lines[j].count('<div')
                    depth -= lines[j].count('</div>')
                    if depth <= 0 and j > i + 1:
                        break
                j += 1
            out.extend([
                '                        <a class="nav-link" th:href="@{/merchant/ai/workbench}"><i class="fas fa-th me-2"></i><span>AI 工作台</span></a>',
                '                        <a class="nav-link" th:href="@{/merchant/ai/pipeline}"><i class="fas fa-route me-2"></i><span>AI 内容流水线</span></a>',
                '                        <a class="nav-link" th:href="@{/merchant/ai/drafts}"><i class="fas fa-folder-open me-2"></i><span>AI 草稿箱</span></a>',
            ])
            continue
        out.append(ln)
    io.open(p, 'w', encoding='utf-8', newline='').write('\n'.join(out))
    print('FALLBACK_REPLACED')
