# -*- coding: utf-8 -*-
"""
把「原版增量改造」合并进正式模板。
- 源：_preview_src.html（= 你的原版 + 真实接口接线 + 本地 mock）
- 目标：mod-merchant/.../merchant/ai/pipeline.html
- 动作：仅剥离「本地静态预览 mock 段」，其余原样写入
用法： python _merge_to_template.py            # 试运行，只报告不写入
       python _merge_to_template.py --write     # 真正写入（会先备份）
"""
import io, re, sys, os, shutil, datetime

SRC = r'D:\workspace-java\lenscabin-platform\_preview_src.html'
DST = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\ai\pipeline.html'

s = io.open(SRC, encoding='utf-8').read()

marker = '/* ===== 本地静态预览：mock 后端返回'
i = s.find(marker)
if i < 0:
    print('FAIL: 未找到 mock 标记'); sys.exit(1)

# mock 段以最近的 "})();" 结束
j = s.find('})();', i)
if j < 0:
    print('FAIL: 未找到 mock 结束'); sys.exit(1)
j += len('})();')

cleaned = s[:i] + s[j:]
# 去掉可能残留的空行
cleaned = re.sub(r'\n{3,}', '\n\n', cleaned)

print('源文件行数      :', s.count('\n'))
print('剥离 mock 后行数:', cleaned.count('\n'))
print('剩余 mock 标记  :', cleaned.count(marker))
print('draftList 存在  :', 'id="draftList"' in cleaned)
print('platGrid  存在  :', 'id="platGrid"' in cleaned)
print('regenerate 调用 :', cleaned.count('/regenerate'))
print('step/{n}/edit   :', cleaned.count('/step/\' + PL_STEP + \'/edit'))

if '--write' not in sys.argv:
    print('\n[试运行] 未写入。加 --write 才真正合并。')
    sys.exit(0)

ts = datetime.datetime.now().strftime('%Y%m%d-%H%M%S')
bak = DST + '.bak-merge-' + ts
shutil.copy2(DST, bak)
io.open(DST, 'w', encoding='utf-8').write(cleaned)
print('\n已备份原模板 ->', bak)
print('已写入正式模板 ->', DST, '行数', cleaned.count('\n'))
