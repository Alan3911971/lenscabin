# -*- coding: utf-8 -*-
import io

p = r"D:\workspace-java\lenscabin-platform\规矩文档.txt"
r = io.open(p, 'r', encoding='utf-8').read()
# 替换单反斜杠引用 docs\知识图谱.md -> 知识图谱.txt
r2 = r.replace('docs\\知识图谱.md', '知识图谱.txt')
io.open(p, 'w', encoding='utf-8').write(r2)
print("replaced count:", r.count('docs\\知识图谱.md'))
# 验证
r3 = io.open(p, 'r', encoding='utf-8').read()
print("remaining 'docs\\知识图谱':", r3.count('docs\\知识图谱'))
print("new refs '知识图谱.txt':", r3.count('知识图谱.txt'))
