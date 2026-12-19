# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复recommendKeywords函数里的模板字符串问题，改用字符串拼接
old_recommend = '''
            // 生成推荐HTML，最多显示5个
            let html = '';
            Array.from(recommended).slice(0, 5).forEach(keyword => {
                html += `<span onclick="addKeyword('${keyword}')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">${keyword}</span>`;
            });
            recommendDiv.innerHTML = html;
'''

new_recommend = '''
            // 生成推荐HTML，最多显示5个
            var html = '';
            Array.from(recommended).slice(0, 5).forEach(function(keyword) {
                html += '<span onclick="addKeyword(\\'' + keyword + '\\')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">' + keyword + '</span>';
            });
            recommendDiv.innerHTML = html;
'''

if old_recommend in content:
    content = content.replace(old_recommend, new_recommend)
    print("修复了recommendKeywords函数里的模板字符串问题")
else:
    print("未找到旧的recommend函数")

# 修复renderTaskList里的模板字符串问题，改用字符串拼接
old_render = '''
            container.innerHTML = tasks.map(task => `
                <div class="task-item" onclick="showDetail('${task.id}')" style="padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; margin-bottom: 12px; cursor: pointer; transition: all 0.15s ease; background: #ffffff; line-height: 1.6; z-index: 1; position: relative;">
                    <div class="task-title" style="font-size: 15px; font-weight: 600; margin-bottom: 8px; color: #09090b; margin-top: 0;">${task.title}</div>
                    <div class="task-meta" style="display: flex; align-items: center; gap: 12px; font-size: 13px; color: #71717a; flex-wrap: wrap;">
                        <span class="task-status status-${task.status}" style="padding: 4px 10px; border-radius: 9999px; font-size: 12px; font-weight: 500;">${task.status}</span>
                        <span><i class="far fa-clock"></i> ${new Date(task.createdAt).toLocaleString()}</span>
                        <span><i class="fas fa-layer-group"></i> ${task.currentStep}/5</span>
                    </div>
                </div>
            `).join('');
'''

new_render = '''
            container.innerHTML = tasks.map(function(task) {
                return '<div class="task-item" onclick="showDetail(\\'' + task.id + '\\')" style="padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; margin-bottom: 12px; cursor: pointer; transition: all 0.15s ease; background: #ffffff; line-height: 1.6; z-index: 1; position: relative;">' +
                    '<div class="task-title" style="font-size: 15px; font-weight: 600; margin-bottom: 8px; color: #09090b; margin-top: 0;">' + task.title + '</div>' +
                    '<div class="task-meta" style="display: flex; align-items: center; gap: 12px; font-size: 13px; color: #71717a; flex-wrap: wrap;">' +
                        '<span class="task-status status-' + task.status + '" style="padding: 4px 10px; border-radius: 9999px; font-size: 12px; font-weight: 500;">' + task.status + '</span>' +
                        '<span><i class="far fa-clock"></i> ' + new Date(task.createdAt).toLocaleString() + '</span>' +
                        '<span><i class="fas fa-layer-group"></i> ' + task.currentStep + '/5</span>' +
                    '</div>' +
                '</div>';
            }).join('');
'''

if old_render in content:
    content = content.replace(old_render, new_render)
    print("修复了renderTaskList函数里的模板字符串问题")
else:
    print("未找到旧的render函数")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("JS语法错误修复完成")
