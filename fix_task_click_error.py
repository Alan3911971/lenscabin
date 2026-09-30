# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复1：给task.id加上引号
old_task_item = '''
                <div class="task-item" onclick="showDetail(${task.id})" style="padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; margin-bottom: 12px; cursor: pointer; transition: all 0.15s ease; background: #ffffff; line-height: 1.6; z-index: 1; position: relative;">
'''

new_task_item = '''
                <div class="task-item" onclick="showDetail('${task.id}')" style="padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; margin-bottom: 12px; cursor: pointer; transition: all 0.15s ease; background: #ffffff; line-height: 1.6; z-index: 1; position: relative;">
'''

if old_task_item in content:
    content = content.replace(old_task_item, new_task_item)
    print("修复了task.id引号问题")
else:
    print("未找到旧的task-item")

# 修复2：给showDetail函数加容错，防止元素不存在报错
old_show_detail = '''
        function showDetail(taskId) {
            currentTaskId = taskId;
            document.getElementById('createCard').style.display = 'none';
            document.getElementById('taskListCard').style.display = 'none';
            document.getElementById('detailCard').style.display = 'block';
            loadTaskDetail(taskId);
        }
'''

new_show_detail = '''
        function showDetail(taskId) {
            try {
                currentTaskId = taskId;
                document.getElementById('createCard').style.display = 'none';
                document.getElementById('taskListCard').style.display = 'none';
                document.getElementById('detailCard').style.display = 'block';
                loadTaskDetail(taskId);
            } catch (e) {
                alert('打开任务详情失败: ' + e.message);
            }
        }
'''

if old_show_detail in content:
    content = content.replace(old_show_detail, new_show_detail)
    print("给showDetail函数加了容错")
else:
    print("未找到旧的showDetail函数")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("任务点击错误修复完成")
