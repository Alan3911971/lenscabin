# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复1：给任务列表加滚动条
old_task_list = '''
            <div id="taskList">
                <div class="loading"><i class="fas fa-spinner"></i><p style="margin-top: 8px;">加载中...</p></div>
            </div>
'''

new_task_list = '''
            <div id="taskList" style="max-height: 600px; overflow-y: auto; padding-right: 8px;">
                <div class="loading"><i class="fas fa-spinner"></i><p style="margin-top: 8px;">加载中...</p></div>
            </div>
'''

if old_task_list in content:
    content = content.replace(old_task_list, new_task_list)
    print("添加了任务列表滚动条")
else:
    print("未找到旧的taskList")

# 修复2：确保任务点击事件正常，加上z-index
old_task_item = '''
                <div class="task-item" onclick="showDetail(${task.id})" style="padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; margin-bottom: 12px; cursor: pointer; transition: all 0.15s ease; background: #ffffff; line-height: 1.6;">
'''

new_task_item = '''
                <div class="task-item" onclick="showDetail(${task.id})" style="padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; margin-bottom: 12px; cursor: pointer; transition: all 0.15s ease; background: #ffffff; line-height: 1.6; z-index: 1; position: relative;">
'''

if old_task_item in content:
    content = content.replace(old_task_item, new_task_item)
    print("修复了任务点击事件")
else:
    print("未找到旧的task-item")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("修复完成")
