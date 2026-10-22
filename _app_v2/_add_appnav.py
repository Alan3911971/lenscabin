# -*- coding: utf-8 -*-
"""给 chat/order/ship/refunds/fission 五个页面加常驻底部主导航 .appnav。
固定定位，插在 </body> 前即可，不受 .view 切换影响。"""
import io, os, re

ICON = {
 'chat': '<path d="M4 5.5h16v11H9l-5 4v-15Z" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/>',
 'todo': '<rect x="4" y="4" width="16" height="17" rx="2.5" stroke="currentColor" stroke-width="1.8"/><path d="M8.5 9.5h7M8.5 13.5h7M8.5 17h4" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
 'ship': '<path d="M3 7.5 12 3l9 4.5v9L12 21l-9-4.5v-9Z" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/><path d="M3 7.5 12 12l9-4.5M12 12v9" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/>',
 'records': '<circle cx="12" cy="12" r="8.5" stroke="currentColor" stroke-width="1.8"/><path d="M12 7.5V12l3 2" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
 'me': '<circle cx="12" cy="8.5" r="3.8" stroke="currentColor" stroke-width="1.8"/><path d="M4.5 20c1.4-3.6 4.2-5.4 7.5-5.4s6.1 1.8 7.5 5.4" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
}
LABEL = {'chat':'开单','todo':'待办','ship':'发货','records':'记录','me':'我的'}
ORDER = ['chat','todo','ship','records','me']

def tab(key, active):
    on = ' on' if key==active else ''
    oc = '' if key==active else " onclick=\"AppGo('%s.html')\"" % key
    return ('<button class="t%s"%s><span class="ic" aria-hidden="true"><svg width="22" height="22" '
            'viewBox="0 0 24 24" fill="none">%s</svg></span>%s</button>') % (on, oc, ICON[key], LABEL[key])

def nav(active):
    inner = '\n  '.join(tab(k, active) for k in ORDER)
    return '<div class="appnav" role="navigation" aria-label="主导航">\n  %s\n</div>\n' % inner

TARGETS = [('chat.html','chat'),('order.html','chat'),('ship.html','ship'),
           ('refunds.html',None),('fission.html',None)]

for fn, active in TARGETS:
    s = io.open(fn, encoding='utf-8').read()
    if 'class="appnav"' in s:
        print('skip(already has appnav):', fn); continue
    if '<body class="page-chat">' in s:
        s = s.replace('<body class="page-chat">', '<body class="page-chat has-appnav">', 1)
    elif '<body>' in s:
        s = s.replace('<body>', '<body class="has-appnav">', 1)
    else:
        print('WARN body tag not matched:', fn)
    s = s.replace('</body>', nav(active) + '</body>', 1)
    io.open(fn, 'w', encoding='utf-8', newline='\n').write(s)
    print('done:', fn, 'active=', active)
