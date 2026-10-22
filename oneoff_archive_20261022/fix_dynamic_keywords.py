# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 找到热门关键词部分，改成动态推荐
old_hot_keywords = '''
            <div style="margin: 16px 0;">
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
'''

new_hot_keywords = '''
            <div style="margin: 16px 0;">
                <p style="font-size: 13px; color: #71717a; margin-bottom: 8px; font-weight: 500;">
                    <i class="fas fa-fire" style="color: #ef4444;"></i> 相关热门关键词（点击一键添加）
                </p>
                <div id="keywordRecommend" style="display: flex; flex-wrap: wrap; gap: 8px;">
                    <span style="padding: 6px 12px; background: #f4f4f5; border: 1px solid #e4e4e7; border-radius: 9999px; font-size: 13px; color: #71717a;">输入内容后自动推荐相关关键词</span>
                </div>
            </div>
'''

if old_hot_keywords in content:
    content = content.replace(old_hot_keywords, new_hot_keywords)
    print("改成了动态关键词推荐区域")
else:
    print("未找到旧的热门关键词区域")

# 找到addKeyword函数，改成动态推荐
old_add_keyword = '''
        function addKeyword(keyword) {
            const textarea = document.getElementById('taskTitle');
            if (textarea.value) {
                textarea.value = textarea.value + '，' + keyword;
            } else {
                textarea.value = keyword;
            }
            textarea.focus();
        }
'''

new_add_keyword = '''
        // 关键词库
        const keywordLibrary = {
            '工厂': ['工厂直销', '源头工厂', '工厂直供', '高性价比', '保修包退', '不满意包退'],
            '直销': ['工厂直销', '没有中间商', '省差价', '性价比高', '品质保障', '售后无忧'],
            '防蓝光': ['防蓝光', '护眼', '长时间看电脑', '上班族', '防辐射', '舒适'],
            '钛架': ['轻量钛架', '超轻', '不压鼻', '耐用', '商务', '高端'],
            '近视': ['近视眼镜', '配眼镜', '光学镜片', '清晰', '矫正视力', '专业验光'],
            '渐进': ['渐进多焦点', '远近两用', '不用换眼镜', '中老年人', '方便', '实用'],
            '墨镜': ['墨镜', '太阳镜', '防晒', '开车', '时尚', '防紫外线'],
            '夹片': ['夹片', '磁吸', '一镜两用', '方便', '多功能', '实用'],
            '时尚': ['时尚', '百搭', '好看', '潮流', '显脸小', '修饰脸型'],
            '学生': ['学生', '平价', '性价比高', '轻量', '校园', '实用'],
            '商务': ['商务', '高端', '稳重', '职场', '品质', '精英'],
            '保修': ['保修', '包退', '售后保障', '用坏包换', '7天无理由', '放心购买'],
            '价格': ['99元', '平价', '划算', '便宜', '性价比高', '活动价'],
            '舒适': ['舒适', '不压鼻', '轻量', '久戴不累', '贴合', '透气']
        };

        function recommendKeywords() {
            const text = document.getElementById('taskTitle').value;
            const recommendDiv = document.getElementById('keywordRecommend');
            if (!text.trim()) {
                recommendDiv.innerHTML = '<span style="padding: 6px 12px; background: #f4f4f5; border: 1px solid #e4e4e7; border-radius: 9999px; font-size: 13px; color: #71717a;">输入内容后自动推荐相关关键词</span>';
                return;
            }
            const recommended = new Set();
            // 匹配关键词库
            for (const key in keywordLibrary) {
                if (text.includes(key)) {
                    keywordLibrary[key].forEach(k => recommended.add(k));
                }
            }
            // 如果没有匹配到，推荐默认热门词
            if (recommended.size === 0) {
                recommended.add('工厂直销');
                recommended.add('高性价比');
                recommended.add('时尚百搭');
                recommended.add('品质保障');
                recommended.add('售后无忧');
            }
            // 生成推荐HTML，最多显示5个
            let html = '';
            Array.from(recommended).slice(0, 5).forEach(keyword => {
                html += `<span onclick="addKeyword('${keyword}')" style="padding: 6px 12px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 9999px; font-size: 13px; color: #dc2626; cursor: pointer; transition: all 0.15s ease;">${keyword}</span>`;
            });
            recommendDiv.innerHTML = html;
        }

        function addKeyword(keyword) {
            const textarea = document.getElementById('taskTitle');
            if (textarea.value && !textarea.value.includes(keyword)) {
                textarea.value = textarea.value + '，' + keyword;
            }
            textarea.focus();
            recommendKeywords();
        }
'''

if old_add_keyword in content:
    content = content.replace(old_add_keyword, new_add_keyword)
    print("改成了动态关键词推荐函数")
else:
    print("未找到旧的addKeyword函数")

# 给textarea加oninput事件
old_textarea = '''
                <textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚" style="width: 100%; min-height: 80px; padding: 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; line-height: 1.5; resize: vertical;"></textarea>
'''

new_textarea = '''
                <textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚" style="width: 100%; min-height: 80px; padding: 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; line-height: 1.5; resize: vertical;" oninput="recommendKeywords()"></textarea>
'''

if old_textarea in content:
    content = content.replace(old_textarea, new_textarea)
    print("给textarea加了oninput事件")
else:
    print("未找到旧的textarea")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("动态关键词推荐功能开发完成")
