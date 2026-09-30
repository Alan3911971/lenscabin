# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    lines = f.readlines()

# 找到要插入的位置：在第242行（索引241）之前插入
insert_pos = 241
hot_keywords_html = '''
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

# 插入内容
lines.insert(insert_pos, hot_keywords_html)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.writelines(lines)

print("热门关键词推荐区域插入完成")
