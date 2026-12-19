# -*- coding: utf-8 -*-
import re, io

p = r"D:\workspace-java\lenscabin-platform\规矩文档.txt"
r = io.open(p, 'r', encoding='utf-8').read()
print("REMAIN docs refs:")
for m in re.finditer(r'docs[^\s\\"]*', r):
    print("  ", m.group(0), "line:", r[:m.start()].count('\n') + 1)

p2 = r"D:\workspace-java\lenscabin-platform\知识图谱.txt"
head = io.open(p2, 'r', encoding='utf-8').read()[:400]
print("===知识图谱.txt head===")
print(head)
print("===尾部===")
print(io.open(p2, 'r', encoding='utf-8').read()[-200:])
