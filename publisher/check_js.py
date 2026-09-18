# -*- coding: utf-8 -*-
import io, re, subprocess, os, tempfile

s = io.open(r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\guide-orders.html', encoding='utf-8').read()
i = s.find('aiAssistDraftData')
start = s.rfind('<script>', 0, i)
end = s.find('</script>', i)
seg = s[start+8:end]
print('len:', len(seg))
# 提取可疑正则 /</g
for m in re.finditer(r'/\W', seg):
    print('REGEX-START:', repr(m.group(0)))
# node 语法检查
p = r'D:\workspace-java\lenscabin-platform\publisher\_check.js'
io.open(p, 'w', encoding='utf-8', newline='').write(seg)
r = subprocess.run(['node', '--check', p], capture_output=True, text=True)
print('NODE_STDOUT:', r.stdout[-500:] if r.stdout else '')
print('NODE_STDERR:', r.stderr[-800:] if r.stderr else '')
