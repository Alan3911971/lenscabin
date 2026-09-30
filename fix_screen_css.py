# 读取文件
with open('mod-merchant/src/main/resources/static/merchant/merchant.css', 'r', encoding='utf-8') as f:
    content = f.read()

# 在全局Shadcn覆盖开头添加排除大屏的规则
old_start = '''/* ==================== Shadcn UI 全局风格覆盖 ==================== */
/* 内容区背景改为浅灰色 */
body {
    background: #f8fafc !important;
}'''

new_start = '''/* ==================== Shadcn UI 全局风格覆盖 ==================== */
/* 大屏页面不应用Shadcn风格，保持黑色科技风 */
body.fs-board, .fs-board {
    background: #070e1a !important;
}
.fs-board .card, .fs-board .kpi-card, .fs-board .stat-card, .fs-board .panel, .fs-board .box {
    background: #0d1829 !important;
    border: 1px solid #1e3a5f !important;
    border-radius: 4px !important;
    box-shadow: none !important;
}

/* 内容区背景改为浅灰色 */
body:not(.fs-board) {
    background: #f8fafc !important;
}'''

if old_start in content:
    content = content.replace(old_start, new_start)
    print("已添加大屏排除规则！大屏保持黑色科技风，不影响！")
else:
    print("未找到旧的Shadcn开头")

# 写回文件
with open('mod-merchant/src/main/resources/static/merchant/merchant.css', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
