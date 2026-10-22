# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复1：调整描述输入框高度变小
old_textarea = '''
                    <textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚" style="width: 100%; min-height: 120px; padding: 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; resize: vertical;"></textarea>
'''

new_textarea = '''
                    <textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚" style="width: 100%; min-height: 80px; padding: 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; resize: vertical;"></textarea>
'''

if old_textarea in content:
    content = content.replace(old_textarea, new_textarea)
    print("调整了描述输入框高度")
else:
    print("未找到旧的textarea")

# 修复2：在描述输入框下面增加热门关键词推荐区域
old_upload = '''
                    <p style="font-size: 13px; color: #71717a; margin-top: 12px; margin-bottom: 8px;">
                        <i class="fas fa-image"></i> 产品图（可选，最多5张，视频生成时作为视觉参考）
                    </p>
'''

new_upload = '''
                    <div style="margin-top: 16px; margin-bottom: 12px;">
                        <p style="font-size: 13px; color: #71717a; margin-bottom: 8px; font-weight: 500;">
                            <i class="fas fa-fire" style="color: #ef4444;"></i> 热门关键词推荐（点击一键添加）
                        </p>
                        <div style="display: flex; flex-wrap: wrap; gap: 8px;">
                            <span onclick="addKeyword('工厂直销品牌眼镜')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">工厂直销品牌眼镜</span>
                            <span onclick="addKeyword('新款防蓝光眼镜')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">新款防蓝光眼镜</span>
                            <span onclick="addKeyword('轻量钛架近视眼镜')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">轻量钛架近视眼镜</span>
                            <span onclick="addKeyword('渐进多焦点镜片')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">渐进多焦点镜片</span>
                            <span onclick="addKeyword('磁吸墨镜夹片')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">磁吸墨镜夹片</span>
                        </div>
                    </div>

                    <p style="font-size: 13px; color: #71717a; margin-top: 12px; margin-bottom: 8px;">
                        <i class="fas fa-image"></i> 产品图（可选，最多5张，视频生成时作为视觉参考）
                    </p>
'''

if old_upload in content:
    content = content.replace(old_upload, new_upload)
    print("添加了热门关键词推荐区域")
else:
    print("未找到旧的上传区域")

# 修复3：添加addKeyword函数
old_filter_tasks = '''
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
'''

new_filter_tasks = '''
        function addKeyword(keyword) {
            const textarea = document.getElementById('taskTitle');
            if (textarea.value) {
                textarea.value = textarea.value + '，' + keyword;
            } else {
                textarea.value = keyword;
            }
            textarea.focus();
        }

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
'''

if old_filter_tasks in content:
    content = content.replace(old_filter_tasks, new_filter_tasks)
    print("添加了addKeyword函数")
else:
    print("未找到旧的filterTasks函数")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("热门关键词推荐功能开发完成")
