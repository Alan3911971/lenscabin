# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 找到快捷操作部分，替换成三步卡片
old_start = '        <!-- 快捷操作 -->'
old_end = '        <!-- 最近任务 -->'

# 找到位置
start_idx = content.find(old_start)
end_idx = content.find(old_end)

if start_idx != -1 and end_idx != -1:
    new_section = '''        <!-- 三步完成全平台发布 -->
        <div style="margin-bottom: 20px;">
            <h2 style="font-size: 20px; font-weight: 600; color: #0f172a; letter-spacing: -0.025em; margin: 0;">三步完成全平台发布</h2>
        </div>
        <div class="row g-4" style="margin-bottom: 24px; margin-left: 0; margin-right: 0;">
            <!-- 第一步 绑定平台账号 -->
            <div class="col-md-4" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <a th:href="@{/merchant/platform-accounts}" style="background: #ffffff; border: 1px solid #22c55e; border-radius: 12px; padding: 20px; text-decoration: none; color: #0f172a; display: block; height: 100%; box-shadow: 0 1px 3px rgba(0,0,0,.05); transition: all 0.2s;">
                    <div class="d-flex justify-content-between align-items-start mb-3">
                        <div style="width: 40px; height: 40px; border-radius: 10px; background: #22c55e; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px;">
                            <i class="fas fa-check"></i>
                        </div>
                        <div class="d-flex align-items-center gap-2">
                            <span class="badge bg-success">已完成</span>
                            <i class="fas fa-arrow-right text-secondary" style="font-size: 14px;"></i>
                        </div>
                    </div>
                    <div class="d-flex justify-content-between align-items-center mb-2">
                        <h6 class="fw-bold mb-0">绑定平台账号</h6>
                        <span class="badge bg-danger">新增40个平台</span>
                    </div>
                    <p class="text-secondary small mb-0" style="font-size: 13px;">已绑定6个，点击去绑定更多平台</p>
                </a>
            </div>
            <!-- 第二步 创建发布任务 -->
            <div class="col-md-4" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <a th:href="@{/merchant/ai/pipeline}" style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 20px; text-decoration: none; color: #0f172a; display: block; height: 100%; box-shadow: 0 1px 3px rgba(0,0,0,.05); transition: all 0.2s;">
                    <div class="d-flex justify-content-between align-items-start mb-3">
                        <div style="width: 40px; height: 40px; border-radius: 10px; background: #18181b; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px;">
                            <i class="fas fa-bolt"></i>
                        </div>
                        <div class="d-flex align-items-center gap-2">
                            <span class="badge bg-dark">进行中</span>
                            <i class="fas fa-arrow-right text-secondary" style="font-size: 14px;"></i>
                        </div>
                    </div>
                    <div class="d-flex justify-content-between align-items-center mb-2">
                        <h6 class="fw-bold mb-0">创建发布任务</h6>
                        <div class="d-flex gap-1">
                            <span class="badge bg-warning text-dark">3待审</span>
                            <span class="badge bg-secondary">2待发</span>
                        </div>
                    </div>
                    <p class="text-secondary small mb-0" style="font-size: 13px;">输入产品信息，AI自动生成多平台适配内容，共5个任务</p>
                </a>
            </div>
            <!-- 第三步 审核并发布 -->
            <div class="col-md-4" style="padding-left: 12px; padding-right: 12px; margin-bottom: 16px;">
                <a th:href="@{/merchant/ai/draft-todo}" style="background: #ffffff; border: 1px solid #e4e4e7; border-radius: 12px; padding: 20px; text-decoration: none; color: #0f172a; display: block; height: 100%; box-shadow: 0 1px 3px rgba(0,0,0,.05); transition: all 0.2s; opacity: 0.7;">
                    <div class="d-flex justify-content-between align-items-start mb-3">
                        <div style="width: 40px; height: 40px; border-radius: 10px; background: #a1a1aa; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px;">
                            <i class="fas fa-rocket"></i>
                        </div>
                        <div class="d-flex align-items-center gap-2">
                            <span class="badge bg-light text-dark">待完成</span>
                            <i class="fas fa-arrow-right text-secondary" style="font-size: 14px;"></i>
                        </div>
                    </div>
                    <div class="d-flex justify-content-between align-items-center mb-2">
                        <h6 class="fw-bold mb-0">审核并发布</h6>
                        <span class="badge bg-dark">2个待发布</span>
                    </div>
                    <p class="text-secondary small mb-0" style="font-size: 13px;">内容审核通过后，一键自动发布到所有已绑定平台</p>
                </a>
            </div>
        </div>

        '''
    content = content[:start_idx] + new_section + content[end_idx:]
    print("已替换成三步卡片样式！")
else:
    print(f"未找到位置 start={start_idx}, end={end_idx}")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
