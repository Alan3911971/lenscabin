# -*- coding: utf-8 -*-
import io

SRC = r'D:\workspace-java\lenscabin-platform\_preview_src.html'
s = io.open(SRC, encoding='utf-8').read()

pairs = [
    ("showToast('关键词分组已创建（演示数据）');",
     "showToast('新增分组需要后端关键词分组表，本轮未建表、未接入');"),
    ("showToast('关键词已创建（演示数据）');",
     "showToast('新增关键词需要后端关键词表，本轮未建表、未接入');"),
    ("showToast('请至少选择一组词库组合（演示数据已用默认词）');",
     "showToast('组合拓词依赖关键词表，本轮未接入');"),
    ("'组合拓词完成：已生成 ' + added + ' 个关键词（演示数据）'",
     "'组合拓词依赖关键词表，本轮未接入'"),
    ("showToast('AI 分组已添加到列表（演示数据）');",
     "showToast('AI 生成分组依赖关键词表，本轮未接入');"),
    ("showToast('AI 关键词已添加到列表（演示数据）');",
     "showToast('AI 生成关键词依赖关键词表，本轮未接入');"),
    ("else { showToast(item + '（演示数据）'); }",
     "else { showToast(item + '：该操作尚未接入后端'); }"),
    ("showToast('删除成功（演示数据）');",
     "showToast('删除依赖对应数据表，本轮未接入');"),
]

for a, b in pairs:
    if a in s:
        s = s.replace(a, b)
    else:
        print('MISS:', a[:40])

io.open(SRC, 'w', encoding='utf-8').write(s)
print('演示数据 residual =', s.count('演示数据'))
