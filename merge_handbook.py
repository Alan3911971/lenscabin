# -*- coding: utf-8 -*-
# 将 AI交接手册.md 全文并入规矩文档.txt 末尾，然后删除独立手册文件
import os

base = r'D:\workspace-java\lenscabin-platform'
handbook = os.path.join(base, 'AI交接手册.md')
rules = os.path.join(base, '规矩文档.txt')

h = open(handbook, encoding='utf-8').read()
r = open(rules, encoding='utf-8').read()

section = '''

============================================================
【2026-09-18 新增章节】AI 交接手册（换电脑必读，全文并入）
说明：本节为完整交接手册，含工具使用路径、GitHub 用法、NAS 对接、
环境事实、AI 内容生产体系。换电脑/新 AI 接手先读本节 + 采坑日志 +
shared-memory + 知识图谱，即可无缝继续。
============================================================

''' + h

# 若尚未并入，则追加
if 'AI 交接手册（换电脑必读' not in r:
    with open(rules, 'a', encoding='utf-8') as f:
        f.write(section)
    print('规矩文档: 手册全文已并入')
else:
    print('规矩文档: 已存在手册章节，跳过')

# 校验并入成功
r2 = open(rules, encoding='utf-8').read()
print('校验: 手册章节在规矩文档 =', 'AI 交接手册（换电脑必读' in r2)
print('校验: 换电脑恢复步骤 =', '换电脑恢复步骤' in r2)
print('校验: AI 内容生产与平台发布体系 =', 'AI 内容生产与平台发布体系' in r2)
