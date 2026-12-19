# 读取规矩文档
with open('规矩文档.txt', 'r', encoding='utf-8') as f:
    content = f.read()

# 在文档末尾添加新的规矩
new_rule = """

============================================================
【2026-09-20 新增规矩】AI工作台页面布局统一规范（强制执行）
============================================================

1. **所有AI相关页面必须使用统一的workbench-container布局样式**：
   - padding: 24px 32px（左右对称，不要使用40px 80px）
   - background: #f8fafc（统一浅灰色背景）
   - min-height: calc(100vh - 60px（确保内容撑满屏幕）

2. **卡片样式必须统一为Shadcn UI风格**：
   - 背景色：#ffffff
   - 边框：1px solid #e2e8f0
   - 圆角：12px
   - 阴影：0 1px 3px rgba(0,0,0,0.1)
   - 内边距：24px
   - 底部外边距：20px

3. **页面标题样式必须统一**：
   - 字体大小：28-30px
   - 字重：700
   - 颜色：#0f172a
   - 字母间距：-0.025em
   - 行高：1.2

4. **必须修改的AI页面清单**：
   - workbench.html（AI工作台）
   - pipeline.html（内容生产流水线）
   - chat.html（AI对话）
   - draft-todo.html（草稿待办）
   - draft-review.html（草稿审核）
   - platform-accounts.html（平台账号绑定）

5. **修改后必须编译部署并验证**：
   - 编译：mvn -P prod "-Dmaven.test.skip=true" package -pl mod-merchant -am
   - 部署：scp上传jar包 → 备份旧jar → 替换新jar → 重启服务
   - 验证：HTTP 200 + 页面布局左右对称 + 背景色统一
"""

# 添加新规矩
content += new_rule

# 写回文件
with open('规矩文档.txt', 'w', encoding='utf-8') as f:
    f.write(content)

print('规矩文档已更新')
