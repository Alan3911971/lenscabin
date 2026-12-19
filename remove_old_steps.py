# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 删掉旧的步骤流程部分
old_steps = '''        <!-- 步骤流程 -->
        <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 32px; margin-bottom: 24px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
            <div style="display: flex; align-items: flex-start; justify-content: space-between;">
                <!-- 步骤1 -->
                <div style="flex: 1; text-align: center;">
                    <div style="width: 72px; height: 72px; border-radius: 50%; background: #f0f9ff; border: 2px solid #3b82f6; display: flex; align-items: center; justify-content: center; margin: 0 auto 16px; font-size: 28px; color: #3b82f6;">
                        <i class="fas fa-link"></i>
                    </div>
                    <div style="font-size: 16px; font-weight: 600; color: #0f172a; margin-bottom: 4px;">绑定账号</div>
                    <div style="font-size: 14px; color: #64748b;">连接您的平台账号</div>
                </div>
                <!-- 连接线1 -->
                <div style="flex: 0 0 100px; height: 2px; background: #e2e8f0; margin: 36px 24px 0;"></div>
                <!-- 步骤2 -->
                <div style="flex: 1; text-align: center;">
                    <div style="width: 72px; height: 72px; border-radius: 50%; background: #f0f9ff; border: 2px solid #3b82f6; display: flex; align-items: center; justify-content: center; margin: 0 auto 16px; font-size: 28px; color: #3b82f6;">
                        <i class="fas fa-pen"></i>
                    </div>
                    <div style="font-size: 16px; font-weight: 600; color: #0f172a; margin-bottom: 4px;">创建内容</div>
                    <div style="font-size: 14px; color: #64748b;">AI 生成营销文案</div>
                </div>
                <!-- 连接线2 -->
                <div style="flex: 0 0 100px; height: 2px; background: #e2e8f0; margin: 36px 24px 0;"></div>
                <!-- 步骤3 -->
                <div style="flex: 1; text-align: center;">
                    <div style="width: 72px; height: 72px; border-radius: 50%; background: #f0f9ff; border: 2px solid #3b82f6; display: flex; align-items: center; justify-content: center; margin: 0 auto 16px; font-size: 28px; color: #3b82f6;">
                        <i class="fas fa-rocket"></i>
                    </div>
                    <div style="font-size: 16px; font-weight: 600; color: #0f172a; margin-bottom: 4px;">一键发布</div>
                    <div style="font-size: 14px; color: #64748b;">自动发布到所有平台</div>
                </div>
            </div>
        </div>

'''

if old_steps in content:
    content = content.replace(old_steps, '')
    print("已删掉旧的步骤流程卡片！")
else:
    print("未找到旧步骤流程")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
