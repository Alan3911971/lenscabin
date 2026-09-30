# -*- coding: utf-8 -*-
import subprocess, io, os
os.chdir(r'D:\workspace-java\lenscabin-platform')
def run(cmd):
    p = subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', errors='replace')
    return (p.returncode, (p.stdout or '') + (p.stderr or ''))
files = ['task_board.lenscabin.json', '共享记忆.md', 'server_upload.js',
         'lenscabin-miniapp/order_test.py', 'lenscabin-miniapp/order_test.txt',
         'lenscabin-miniapp/order_test2.py', 'lenscabin-miniapp/order_test2.txt',
         'lenscabin-miniapp/order_db_verify.sql', 'lenscabin-miniapp/cols_check.sql',
         'lenscabin-miniapp/cols_check.out', 'lenscabin-miniapp/upload_log.txt',
         'lenscabin-miniapp/flags_check.txt']
r = []
code, out = run(['git', 'add', '--'] + files)
r.append('== ADD (%d) ==\n%s' % (code, out))
code, out = run(['git', 'commit', '-m', '小程序1.0.85上传成功 + LC-TEST-001完整履约链路测试通过(快递/自取/退费两种模式/后台同步/加工物流字段)'])
r.append('== COMMIT (%d) ==\n%s' % (code, out))
code, out = run(['git', 'push', 'origin', 'HEAD'])
r.append('== PUSH origin (%d) ==\n%s' % (code, out))
code, out = run(['git', 'push', 'nas', 'HEAD'])
r.append('== PUSH nas (%d) ==\n%s' % (code, out))
io.open(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\git_push3.txt', 'w', encoding='utf-8').write('\n'.join(r))
print('done')
