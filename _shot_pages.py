# -*- coding: utf-8 -*-
"""生成三页截图副本：隐藏说明区，指定默认 tab"""
import re
base = open('_miniapp_redesign_preview.html', encoding='utf-8').read()
HIDE = """<style>
header,.notes{display:none!important}
body{background:#e9e7e2;margin:0}
.wrap{display:block!important;padding:0!important;margin:0!important;max-width:none!important}
.phone{position:sticky!important;top:16px!important;margin:0 auto!important}
.screen{height:auto!important;overflow:visible!important;min-height:1200px}
</style></head>"""
for pg in ['index', 'products', 'tryon']:
    s = base.replace('</head>', HIDE, 1)
    def fix(m):
        pid = m.group(1)   # 只有 1 个捕获组！(?: on) 是非捕获
        return '<div class="pg%s" id="pg-%s"' % (' on' if pid == pg else '', pid)
    s = re.sub(r'<div class="pg(?: on)?" id="pg-(\w+)"', fix, s)
    def fixbtn(m):
        dp = m.group(1)
        return '<button data-pg="%s"%s>' % (dp, ' class="on"' if dp == pg else '')
    s = re.sub(r'<button data-pg="(\w+)"( class="on")?>', fixbtn, s)
    def fixtb(m):
        dp = m.group(1)
        return '<div class="t%s" data-pg="%s">' % (' on' if dp == pg else '', dp)
    s = re.sub(r'<div class="t(?: on)?" data-pg="(\w+)">', fixtb, s)
    open('_shot_%s.html' % pg, 'w', encoding='utf-8').write(s)
    print('生成 _shot_%s.html' % pg)
