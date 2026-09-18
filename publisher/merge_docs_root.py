# -*- coding: utf-8 -*-
import hashlib, io, os

base = r"D:\workspace-java\lenscabin-platform"

def sha(p):
    return hashlib.md5(io.open(p, 'rb').read()).hexdigest()

# 1) 确认 知识图谱.txt 与 docs/知识图谱.md 一致
a = sha(os.path.join(base, '知识图谱.txt'))
b = sha(os.path.join(base, 'docs', '知识图谱.md'))
print('知识图谱.txt == docs/知识图谱.md :', a == b, a[:8], b[:8])

# 2) 删除 docs 下本会话新建的三个文件（内容已并入根目录）
for f in ['知识图谱.md', '规矩文档_AI体系补充.md', '采坑日志_AI模块.md']:
    p = os.path.join(base, 'docs', f)
    if os.path.exists(p):
        os.remove(p)
        print('deleted:', f)
    else:
        print('not found:', f)

# 3) 确认根目录四个文档都在
for f in ['规矩文档.txt', '采坑日志.txt', 'shared-memory.json', '知识图谱.txt']:
    p = os.path.join(base, f)
    print(f, '->', os.path.getsize(p) if os.path.exists(p) else 'MISSING')
