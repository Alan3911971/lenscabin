# -*- coding: utf-8 -*-
import subprocess, io, os
os.chdir(r'D:\workspace-java\lenscabin-platform')
def run(cmd):
    p = subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', errors='replace')
    return (p.returncode, (p.stdout or '') + (p.stderr or ''))

r = []
code, out = run(['git', 'remote', '-v'])
r.append('== REMOTES ==\n' + out)

files = [
    r'mod-common\src\main\java\com\lenscabin\common\entity\User.java',
    r'mod-site-api\src\main\java\com\lenscabin\api\controller\ApiAuthController.java',
    '共享记忆.md', '知识图谱.md', '踩坑日志.md',
    'task_board.lenscabin.json',
    r'lenscabin-miniapp\dupe_check.py', r'lenscabin-miniapp\dupe_phase1.sql',
    r'lenscabin-miniapp\dupe_phase2.sql', r'lenscabin-miniapp\dupe_phase2b.sql',
    r'lenscabin-miniapp\dupe_verify.sql', r'lenscabin-miniapp\get_phone.sql',
    r'lenscabin-miniapp\check_phone.sql', r'lenscabin-miniapp\check_test_users.sql',
]
code, out = run(['git', 'add', '--'] + files)
r.append('== ADD (%d) ==\n%s' % (code, out))
code, out = run(['git', 'commit', '-m', 'LC-DU-001 会员手机号唯一约束：User.phone unique + register校验 + idx_phone唯一索引 + 记账部署'])
r.append('== COMMIT (%d) ==\n%s' % (code, out))
code, out = run(['git', 'push', 'origin', 'HEAD'])
r.append('== PUSH origin (%d) ==\n%s' % (code, out))
code, out = run(['git', 'push', 'nas', 'HEAD'])
r.append('== PUSH nas (%d) ==\n%s' % (code, out))
io.open(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\git_push.txt', 'w', encoding='utf-8').write('\n'.join(r))
print('done')
