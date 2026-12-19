# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改mode-selector为内联样式
old_mode = '''                <div class="mode-selector">
                    <div class="mode-card active" data-mode="STEP_REVIEW" onclick="selectMode(this)">
                        <div class="mode-icon">🔍</div>
                        <div>
                            <div class="mode-title">分步审核模式</div>
                            <div class="mode-desc">每步生成后暂停，人工审核通过后进入下一步</div>
                        </div>
                    </div>
                    <div class="mode-card" data-mode="FINAL_REVIEW" onclick="selectMode(this)">
                        <div class="mode-icon">⚡</div>
                        <div>
                            <div class="mode-title">最后审核模式</div>
                            <div class="mode-desc">全自动跑完5步，最后统一审核发布</div>
                        </div>
                    </div>
                </div>'''

new_mode = '''                <div class="mode-selector" style="display: grid; grid-template-columns: 1fr 1fr; gap: 16px; margin: 16px 0;">
                    <div class="mode-card active" data-mode="STEP_REVIEW" onclick="selectMode(this)" style="display: flex; align-items: flex-start; gap: 16px; padding: 20px; border: 1px solid #e2e8f0; border-radius: 12px; background: #fafafa; cursor: pointer;">
                        <div class="mode-icon" style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; background: #18181b; color: #fff; border-radius: 8px; font-size: 20px; flex-shrink: 0;">🔍</div>
                        <div>
                            <div class="mode-title" style="font-size: 15px; font-weight: 600; color: #09090b; margin-bottom: 4px;">分步审核模式</div>
                            <div class="mode-desc" style="font-size: 13px; color: #71717a; line-height: 1.5;">每步生成后暂停，人工审核通过后进入下一步</div>
                        </div>
                    </div>
                    <div class="mode-card" data-mode="FINAL_REVIEW" onclick="selectMode(this)" style="display: flex; align-items: flex-start; gap: 16px; padding: 20px; border: 1px solid #e2e8f0; border-radius: 12px; background: #ffffff; cursor: pointer;">
                        <div class="mode-icon" style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; background: #f4f4f5; border-radius: 8px; font-size: 20px; flex-shrink: 0;">⚡</div>
                        <div>
                            <div class="mode-title" style="font-size: 15px; font-weight: 600; color: #09090b; margin-bottom: 4px;">最后审核模式</div>
                            <div class="mode-desc" style="font-size: 13px; color: #71717a; line-height: 1.5;">全自动跑完5步，最后统一审核发布</div>
                        </div>
                    </div>
                </div>'''

content = content.replace(old_mode, new_mode)

# 修改btn-primary为内联样式，黑色按钮
old_btn = '<button class="btn btn-primary" onclick="startCreate()"><i class="fas fa-rocket"></i> 开始生产</button>'
new_btn = '<button class="btn btn-primary" onclick="startCreate()" style="width: 100%; padding: 12px 24px; font-size: 15px; background: #18181b; color: #fff; border: none; border-radius: 8px; cursor: pointer; margin-top: 8px;"><i class="fas fa-rocket"></i> 开始生产</button>'

content = content.replace(old_btn, new_btn)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('内联样式修改完成')
