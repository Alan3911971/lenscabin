# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复1：调整描述输入框高度变小
old_textarea = '''
                <textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚" style="width: 100%; min-height: 120px; padding: 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; line-height: 1.5; resize: vertical;"></textarea>
'''

new_textarea = '''
                <textarea id="taskTitle" placeholder="例如：新款防蓝光眼镜，适合长时间使用电脑的上班族，主打护眼和时尚" style="width: 100%; min-height: 80px; padding: 12px; border: 1px solid #e4e4e7; border-radius: 8px; font-size: 14px; line-height: 1.5; resize: vertical;"></textarea>
'''

if old_textarea in content:
    content = content.replace(old_textarea, new_textarea)
    print("调整了描述输入框高度")
else:
    print("未找到旧的textarea")

# 修复2：在描述输入框下面增加热门关键词推荐区域
old_upload = '''
            <div class="form-group">
                <input type="file" id="productImageInput" accept="image/*" multiple style="display: none;" onchange="uploadProductImages(this)">
                <button type="button" onclick="document.getElementById('productImageInput').click()" style="display: inline-flex; align-items: center; gap: 8px; padding: 10px 20px; background: #f4f4f5; border: 1px solid #e4e4e7; border-radius: 8px; color: #18181b; font-size: 14px; font-weight: 500; cursor: pointer; transition: all 0.15s ease;">
                    <i class="fas fa-upload"></i> 上传产品图
                </button>
                <span id="imageUploadTip" style="font-size: 12px; color: #999;"></span>
            </div>
'''

new_upload = '''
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

            <div class="form-group">
                <input type="file" id="productImageInput" accept="image/*" multiple style="display: none;" onchange="uploadProductImages(this)">
                <button type="button" onclick="document.getElementById('productImageInput').click()" style="display: inline-flex; align-items: center; gap: 8px; padding: 10px 20px; background: #f4f4f5; border: 1px solid #e4e4e7; border-radius: 8px; color: #18181b; font-size: 14px; font-weight: 500; cursor: pointer; transition: all 0.15s ease;">
                    <i class="fas fa-upload"></i> 上传产品图
                </button>
                <span id="imageUploadTip" style="font-size: 12px; color: #999;"></span>
            </div>
'''

if old_upload in content:
    content = content.replace(old_upload, new_upload)
    print("添加了热门关键词推荐区域")
else:
    print("未找到旧的上传区域")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("修复完成")
