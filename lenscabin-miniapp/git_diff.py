# -*- coding: utf-8 -*-
import subprocess, io, os
os.chdir(r'D:\workspace-java\lenscabin-platform')
r = []
for f in [r'mod-common\src\main\java\com\lenscabin\common\entity\User.java',
          r'mod-site-api\src\main\java\com\lenscabin\api\controller\ApiAuthController.java']:
    out = subprocess.run(['git', 'diff', f], capture_output=True, text=True, encoding='utf-8')
    r.append('===== DIFF: %s =====' % f)
    r.append(out.stdout[:3000])
io.open(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\git_diff.txt', 'w', encoding='utf-8').write('\n'.join(r))
print('done')
