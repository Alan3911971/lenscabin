file = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\layout.html'
with open(file, 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 删除门店后台菜单中的系统设置
old_settings = '''                <div class="menu-group">
                    <button type="button" class="menu-toggle"><span><i class="fas fa-cog me-2"></i>系统设置</span><i class="fas fa-chevron-down"></i></button>
                    <div class="menu-sub">
                        <a class="nav-link" th:href="@{/merchant/staff}"><i class="fas fa-user-tie me-2"></i><span>员工管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/roles}"><i class="fas fa-user-shield me-2"></i><span>角色权限管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/shipping-zones}"><i class="fas fa-store me-2"></i><span>门店管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/devices}"><i class="fas fa-tablet-alt me-2"></i><span>设备管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/dict-config}"><i class="fas fa-book me-2"></i><span>字典配置</span></a>
                        <a class="nav-link" th:href="@{/merchant/sys-logs}"><i class="fas fa-sliders-h me-2"></i><span>系统参数</span></a>
                        <a class="nav-link" th:href="@{/merchant/monitor}"><i class="fas fa-bug me-2"></i><span>监控日志</span></a>
                    </div>
                </div>
'''
content = content.replace(old_settings, '')

# 2. 在商家后台菜单结束后添加通用系统设置
old_end = '''            </div>
            <hr class="border-secondary mx-3"'''
new_end = '''            </div>
            <!-- 通用：系统设置（门店后台和商家后台都可见） -->
            <div th:if="${session.merchantRole == 'MANAGER' or session.merchantRole == 'STAFF' or session.merchantRole == 'OPTICIAN' or session.merchantRole == 'GUIDE' or session.merchantRole == 'FACTORY_ADMIN'}">
                <div class="menu-group">
                    <button type="button" class="menu-toggle"><span><i class="fas fa-cog me-2"></i>系统设置</span><i class="fas fa-chevron-down"></i></button>
                    <div class="menu-sub">
                        <a class="nav-link" th:href="@{/merchant/staff}"><i class="fas fa-user-tie me-2"></i><span>员工管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/roles}"><i class="fas fa-user-shield me-2"></i><span>角色权限管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/shipping-zones}"><i class="fas fa-store me-2"></i><span>门店管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/devices}"><i class="fas fa-tablet-alt me-2"></i><span>设备管理</span></a>
                        <a class="nav-link" th:href="@{/merchant/dict-config}"><i class="fas fa-book me-2"></i><span>字典配置</span></a>
                        <a class="nav-link" th:href="@{/merchant/sys-logs}"><i class="fas fa-sliders-h me-2"></i><span>系统参数</span></a>
                        <a class="nav-link" th:href="@{/merchant/monitor}"><i class="fas fa-bug me-2"></i><span>监控日志</span></a>
                    </div>
                </div>
            </div>
            <hr class="border-secondary mx-3"'''
content = content.replace(old_end, new_end)

with open(file, 'w', encoding='utf-8') as f:
    f.write(content)

print('Done')
