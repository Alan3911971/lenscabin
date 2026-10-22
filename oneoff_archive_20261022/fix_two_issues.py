# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复1：修改selectMode函数，直接修改内联样式
old_select_mode = '''
        function selectMode(el) {
            document.querySelectorAll('.mode-card').forEach(c => c.classList.remove('active'));
            el.classList.add('active');
            currentMode = el.dataset.mode;
        }
'''

new_select_mode = '''
        function selectMode(el) {
            // 重置所有卡片样式
            document.querySelectorAll('.mode-card').forEach(c => {
                c.style.border = '1px solid #e2e8f0';
                c.style.background = '#ffffff';
                const icon = c.querySelector('.mode-icon');
                if (icon) {
                    icon.style.background = '#f4f4f5';
                }
            });
            // 选中当前卡片样式
            el.style.border = '1px solid #18181b';
            el.style.background = '#fafafa';
            const icon = el.querySelector('.mode-icon');
            if (icon) {
                icon.style.background = '#18181b';
            }
            currentMode = el.dataset.mode;
        }
'''

if old_select_mode in content:
    content = content.replace(old_select_mode, new_select_mode)
    print("修复了selectMode函数")
else:
    print("未找到旧的selectMode函数")

# 修复2：在"我的任务"标题旁边加搜索框
old_task_header = '''
            <h3 class="section-title"><i class="fas fa-list"></i> 我的任务</h3>
            <div id="taskList">
'''

new_task_header = '''
            <div style="display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px;">
                <h3 class="section-title" style="margin: 0;"><i class="fas fa-list"></i> 我的任务</h3>
                <input type="text" id="taskSearch" placeholder="搜索任务..." style="padding: 8px 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; width: 240px;" oninput="filterTasks()">
            </div>
            <div id="taskList">
'''

if old_task_header in content:
    content = content.replace(old_task_header, new_task_header)
    print("添加了任务搜索框")
else:
    print("未找到旧的任务标题部分")

# 修复3：添加任务过滤函数
old_show_list = '''
        function showList() {
            document.getElementById('detailCard').style.display = 'none';
            document.getElementById('createCard').style.display = 'block';
            document.getElementById('taskListCard').style.display = 'block';
            loadTasks();
        }
'''

new_show_list = '''
        function filterTasks() {
            const keyword = document.getElementById('taskSearch').value.toLowerCase();
            const tasks = document.querySelectorAll('.task-item');
            tasks.forEach(task => {
                const title = task.querySelector('.task-title').textContent.toLowerCase();
                if (title.includes(keyword)) {
                    task.style.display = 'block';
                } else {
                    task.style.display = 'none';
                }
            });
        }

        function showList() {
            document.getElementById('detailCard').style.display = 'none';
            document.getElementById('createCard').style.display = 'block';
            document.getElementById('taskListCard').style.display = 'block';
            loadTasks();
        }
'''

if old_show_list in content:
    content = content.replace(old_show_list, new_show_list)
    print("添加了任务过滤函数")
else:
    print("未找到旧的showList函数")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("修复完成")
