# -*- coding: utf-8 -*-
import io

base = r"D:\workspace-java\lenscabin-platform"
print("===规矩文档.txt 尾部===")
print(io.open(base + r"\规矩文档.txt", encoding='utf-8').read()[-350:])
print()
print("===采坑日志.txt 尾部===")
print(io.open(base + r"\采坑日志.txt", encoding='utf-8').read()[-250:])
print()
print("===知识图谱.txt 头部===")
print(io.open(base + r"\知识图谱.txt", encoding='utf-8').read()[:200])
