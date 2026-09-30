# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复任务列表渲染，给每个任务加上卡片样式
old_render = '''
            container.innerHTML = tasks.map(task => `
                <div class="task-item" onclick="showDetail(${task.id})">
                    <div class="task-title">${task.title}</div>
                    <div class="task-meta">
                        <span class="task-status status-${task.status}">${task.status}</span>
                        <span><i class="far fa-clock"></i> ${new Date(task.createdAt).toLocaleString()}</span>
                        <span><i class="fas fa-layer-group"></i> ${task.currentStep}/5</span>
                    </div>
                </div>
            `).join('');
'''

new_render = '''
            container.innerHTML = tasks.map(task => `
                <div class="task-item" onclick="showDetail(${task.id})" style="padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; margin-bottom: 12px; cursor: pointer; transition: all 0.15s ease; background: #ffffff; line-height: 1.6;">
                    <div class="task-title" style="font-size: 15px; font-weight: 600; margin-bottom: 8px; color: #09090b; margin-top: 0;">${task.title}</div>
                    <div class="task-meta" style="display: flex; align-items: center; gap: 12px; font-size: 13px; color: #71717a; flex-wrap: wrap;">
                        <span class="task-status status-${task.status}" style="padding: 4px 10px; border-radius: 9999px; font-size: 12px; font-weight: 500;">${task.status}</span>
                        <span><i class="far fa-clock"></i> ${new Date(task.createdAt).toLocaleString()}</span>
                        <span><i class="fas fa-layer-group"></i> ${task.currentStep}/5</span>
                    </div>
                </div>
            `).join('');
'''

if old_render in content:
    content = content.replace(old_render, new_render)
    print("修复了任务列表渲染样式")
else:
    print("未找到旧的渲染代码")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("修复完成")
