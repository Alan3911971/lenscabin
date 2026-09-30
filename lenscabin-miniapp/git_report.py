# -*- coding: utf-8 -*-
import subprocess, io, os
os.chdir(r'D:\workspace-java\lenscabin-platform')
out = subprocess.run(['git', 'status', '--short'], capture_output=True, text=True, encoding='utf-8')
lines = [l for l in out.stdout.splitlines() if l.strip()]
report = 'CHANGED_FILES=%d\n\n' % len(lines)
report += '\n'.join(lines[:60])
io.open(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\git_report.txt', 'w', encoding='utf-8').write(report)
print('report written')
