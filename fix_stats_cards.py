# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 替换统计卡片部分，改成和三步卡片一样的布局
old_stats = '''        <!-- 统计卡片 -->
        <div class="row" style="margin-bottom: 24px; margin-left: 0; margin-right: 0;">
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 24px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div style="width: 48px; height: 48px; border-radius: 12px; background: rgba(34, 197, 94, 0.1); display: flex; align-items: center; justify-content: center; margin-bottom: 16px; color: #22c55e; font-size: 18px;">
                        <i class="fas fa-check-circle"></i>
                    </div>
                    <div style="font-size: 14px; color: #64748b; margin-bottom: 8px;">已发布内容</div>
                    <div style="font-size: 32px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 8px;">0</div>
                    <div style="font-size: 13px; color: #22c55e;">↑ 本周 +8</div>
                </div>
            </div>
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 24px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div style="width: 48px; height: 48px; border-radius: 12px; background: rgba(59, 130, 246, 0.1); display: flex; align-items: center; justify-content: center; margin-bottom: 16px; color: #3b82f6; font-size: 18px;">
                        <i class="fas fa-link"></i>
                    </div>
                    <div style="font-size: 14px; color: #64748b; margin-bottom: 8px;">已绑定平台</div>
                    <div style="font-size: 32px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 8px;">0</div>
                    <div style="font-size: 13px; color: #64748b;">共 6 个平台</div>
                </div>
            </div>
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 24px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div style="width: 48px; height: 48px; border-radius: 12px; background: rgba(234, 179, 8, 0.1); display: flex; align-items: center; justify-content: center; margin-bottom: 16px; color: #eab308; font-size: 18px;">
                        <i class="fas fa-clock"></i>
                    </div>
                    <div style="font-size: 14px; color: #64748b; margin-bottom: 8px;">待处理任务</div>
                    <div style="font-size: 32px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 8px;">0</div>
                    <div style="font-size: 13px; color: #22c55e;">↑ 本周 +2</div>
                </div>
            </div>
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 24px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div style="width: 48px; height: 48px; border-radius: 12px; background: rgba(239, 68, 68, 0.1); display: flex; align-items: center; justify-content: center; margin-bottom: 16px; color: #ef4444; font-size: 18px;">
                        <i class="fas fa-clipboard"></i>
                    </div>
                    <div style="font-size: 14px; color: #64748b; margin-bottom: 8px;">待审核草稿</div>
                    <div style="font-size: 32px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 8px;">0</div>
                    <div style="font-size: 13px; color: #64748b;">需要处理</div>
                </div>
            </div>
        </div>'''

new_stats = '''        <!-- 统计卡片 -->
        <div class="row g-4" style="margin-bottom: 24px; margin-left: 0; margin-right: 0;">
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 20px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div class="d-flex justify-content-between align-items-start mb-3">
                        <div style="width: 40px; height: 40px; border-radius: 10px; background: #22c55e; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px;">
                            <i class="fas fa-check"></i>
                        </div>
                        <span class="badge bg-success">已发布</span>
                    </div>
                    <div style="font-size: 28px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 6px;">12</div>
                    <div style="font-size: 13px; color: #22c55e;">↑ 本周 +8</div>
                </div>
            </div>
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 20px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div class="d-flex justify-content-between align-items-start mb-3">
                        <div style="width: 40px; height: 40px; border-radius: 10px; background: #18181b; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px;">
                            <i class="fas fa-link"></i>
                        </div>
                        <span class="badge bg-dark">已绑定</span>
                    </div>
                    <div style="font-size: 28px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 6px;">6</div>
                    <div style="font-size: 13px; color: #64748b;">共 46 个平台支持</div>
                </div>
            </div>
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 20px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div class="d-flex justify-content-between align-items-start mb-3">
                        <div style="width: 40px; height: 40px; border-radius: 10px; background: #eab308; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px;">
                            <i class="fas fa-clock"></i>
                        </div>
                        <span class="badge bg-warning text-dark">进行中</span>
                    </div>
                    <div style="font-size: 28px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 6px;">5</div>
                    <div style="font-size: 13px; color: #22c55e;">↑ 本周 +2</div>
                </div>
            </div>
            <div class="col-md-3" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <div style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 20px; box-shadow: 0 1px 3px rgba(0,0,0,.05);">
                    <div class="d-flex justify-content-between align-items-start mb-3">
                        <div style="width: 40px; height: 40px; border-radius: 10px; background: #ef4444; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px;">
                            <i class="fas fa-clipboard"></i>
                        </div>
                        <span class="badge bg-danger">待处理</span>
                    </div>
                    <div style="font-size: 28px; font-weight: 700; color: #0f172a; line-height: 1; margin-bottom: 6px;">3</div>
                    <div style="font-size: 13px; color: #ef4444;">需要审核</div>
                </div>
            </div>
        </div>'''

if old_stats in content:
    content = content.replace(old_stats, new_stats)
    print("统计卡片已改成统一布局！")
else:
    print("未找到旧统计卡片")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
