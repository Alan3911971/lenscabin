# -*- coding: utf-8 -*-
import subprocess, io, os
os.chdir(r'D:\workspace-java\lenscabin-platform')
def run(cmd):
    p = subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', errors='replace')
    return (p.returncode, (p.stdout or '') + (p.stderr or ''))
r = []
code, out = run(['git', 'add', '--', 'task_board.lenscabin.json', '共享记忆.md'])
r.append('== ADD (%d) ==\n%s' % (code, out))
code, out = run(['git', 'commit', '-m', 'LC-MINI-001~004 小程序UI修复核实完成：图片URL/processing状态/价格分转元/getUserProfile废弃(修复已就位, 语法OK) + 记账'])
r.append('== COMMIT (%d) ==\n%s' % (code, out))
code, out = run(['git', 'push', 'origin', 'HEAD'])
r.append('== PUSH origin (%d) ==\n%s' % (code, out))
code, out = run(['git', 'push', 'nas', 'HEAD'])
r.append('== PUSH nas (%d) ==\n%s' % (code, out))
io.open(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\git_push2.txt', 'w', encoding='utf-8').write('\n'.join(r))
print('done')
