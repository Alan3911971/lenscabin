# -*- coding: utf-8 -*-
"""member.html 上线前自检：Thymeleaf 敏感序列 + JS 语法。"""
import re
import subprocess
import sys

sys.stdout.reconfigure(encoding='utf-8')

F = 'mod-merchant/src/main/resources/templates/merchant/ai/member.html'
s = open(F, encoding='utf-8').read()
print('member.html 字符数 =', len(s))
print('裸 [[ 个数 =', len(re.findall(r'\[\[', s)))
print('/*[[ 官方内联写法 =', len(re.findall(r'/\*\[\[', s)))
print('裸 [(${ =', len(re.findall(r'\[\(\$\{', s)))

i = s.find('<!-- AI_CENTER_TOGGLE_START -->')
j = s.find('<script', i)
k = s.find('</script>', j)
js = s[j + len('<script>'):k]
open('_mem_js_check.js', 'w', encoding='utf-8').write(js)
print('抽出 JS 字符数 =', len(js))
print('map.push 存在 =', 'map.push' in js)
print('旧写法 [[ 残留 =', '[[' in js)

r = subprocess.run(['node', '--check', '_mem_js_check.js'],
                   capture_output=True, text=True, shell=True)
print('node --check exit =', r.returncode)
if r.returncode != 0:
    print('STDERR:', r.stderr[-1200:])

# 关键功能点自检
for kw in ['renderMembers', 'renderBinds', 'renderStats', 'fillRoles',
           'function load', "fetch(API)", 'member/save', 'member/status',
           'member/wx/unbind', 'aiModeBtn', 'restoreDemo']:
    print('  %-18s = %s' % (kw, kw in js or kw in s))
