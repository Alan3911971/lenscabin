# -*- coding: utf-8 -*-
"""修复嵌入 JS：欢迎语 \\n 转义错误 → 移除旧嵌入段，重新用正确 \\\\n 嵌入"""
import io, re

def strip_widget(s, markers):
    """移除已嵌入的组件块（<style>#aiAssistFab... 到对应 </script>）"""
    # 找起始 <style>（含 fab id）
    for fab in markers:
        i = s.find(fab)
        if i < 0:
            continue
        # 找这个 fab 所在 style 块开始（往前找最近的 '<style>')
        style_start = s.rfind('<style>', 0, i)
        # 找这个 style 块结束
        style_end = s.find('</style>', i)
        # 找 script 块（fab 之后第一个 <script> 到 </script>）
        script_start = s.find('<script>', style_end)
        script_end = s.find('</script>', script_start)
        # 计算删除范围：style_start 到 script_end + len('</script>')
        del_start = style_start
        del_end = script_end + len('</script>')
        # 前面可能还有注释行 <!-- ===== ... ===== -->
        comment_start = s.rfind('<!-- =====', 0, style_start)
        if comment_start >= 0 and s.find('===== -->', comment_start) < style_start:
            del_start = comment_start
        return s[:del_start] + s[del_end:].lstrip('\n')
    return s

# 1. 清理 guide-orders.html 旧段
p1 = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\guide-orders.html'
s1 = io.open(p1, encoding='utf-8').read()
s1 = strip_widget(s1, ['aiAssistFab'])
io.open(p1, 'w', encoding='utf-8', newline='').write(s1)
print('stripped guide-orders:', 'aiAssistFab' not in s1)

# 2. 清理 3 个页面旧段
for f in ['products.html', 'inventory-overview.html', 'comments.html']:
    p = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\\' + f
    s = io.open(p, encoding='utf-8').read()
    s = strip_widget(s, ['aibFab'])
    io.open(p, 'w', encoding='utf-8', newline='').write(s)
    print('stripped', f, ':', 'aibFab' not in s)
