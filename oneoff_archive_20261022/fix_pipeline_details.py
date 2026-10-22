# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 修复textarea样式
old_textarea = '<textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚"></textarea>'
new_textarea = '<textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚" style="width: 100%; min-height: 120px; padding: 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; line-height: 1.5; resize: vertical;"></textarea>'

if old_textarea in content:
    content = content.replace(old_textarea, new_textarea)
    print("修复了textarea样式")

# 2. 修复按钮颜色，把蓝色改成黑色
old_btn = 'style="background: #3b82f6 !important; color: #fff !important; border: none !important; border-radius: 8px !important; padding: 10px 24px !important; font-size: 14px !important; font-weight: 600 !important; cursor: pointer !important; display: inline-flex !important; align-items: center !important; gap: 6px !important; margin-top: 16px !important;"'
new_btn = 'style="background: #18181b !important; color: #fff !important; border: none !important; border-radius: 8px !important; padding: 10px 24px !important; font-size: 14px !important; font-weight: 600 !important; cursor: pointer !important; display: inline-flex !important; align-items: center !important; gap: 6px !important; margin-top: 16px !important; width: 100%; justify-content: center;"'

if old_btn in content:
    content = content.replace(old_btn, new_btn)
    print("修复了按钮颜色和宽度")

# 3. 修复任务列表渲染，确保每个任务都是卡片样式
# 找到renderTasks函数
old_render = '''
        function renderTasks(tasks) {
            const container = document.getElementById('taskList');
            if (!tasks || !tasks.length) {
                container.innerHTML = '<div class="empty-state"><i class="fas fa-inbox"></i><p>暂无任务，创建第一个内容生产任务吧</p></div>';
                return;
            }
            container.innerHTML = tasks.map(t => `
                <div class="task-item" onclick="openTask(${t.id})">
                    <div class="task-title">${t.title || t.topic || '未命名任务'}</div>
                    <div class="task-meta">
                        <span class="task-status status-${t.status}">${t.status}</span>
                        <span><i class="far fa-clock"></i> ${t.createdAt ? new Date(t.createdAt).toLocaleString() : '-'}</span>
                        <span><i class="fas fa-image"></i> ${t.images || 0}</span>
                    </div>
                </div>
            `).join('');
        }
'''

new_render = '''
        function renderTasks(tasks) {
            const container = document.getElementById('taskList');
            if (!tasks || !tasks.length) {
                container.innerHTML = '<div class="empty-state"><i class="fas fa-inbox"></i><p>暂无任务，创建第一个内容生产任务吧</p></div>';
                return;
            }
            container.innerHTML = tasks.map(t => `
                <div class="task-item" onclick="openTask(${t.id})" style="margin-bottom: 12px; padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; background: #fff; transition: all 0.15s ease;">
                    <div class="task-title" style="font-size: 15px; font-weight: 600; margin-bottom: 8px; color: #09090b;">${t.title || t.topic || '未命名任务'}</div>
                    <div class="task-meta" style="display: flex; align-items: center; gap: 12px; font-size: 13px; color: #71717a; flex-wrap: wrap;">
                        <span class="task-status status-${t.status}" style="padding: 4px 10px; border-radius: 9999px; font-size: 12px; font-weight: 500;">${t.status}</span>
                        <span><i class="far fa-clock"></i> ${t.createdAt ? new Date(t.createdAt).toLocaleString() : '-'}</span>
                        <span><i class="fas fa-image"></i> ${t.images || 0}</span>
                    </div>
                </div>
            `).join('');
        }
'''

if old_render in content:
    content = content.replace(old_render, new_render)
    print("修复了任务列表渲染")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("所有细节修复完成")
