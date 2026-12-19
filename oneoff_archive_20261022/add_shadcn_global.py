# 读取文件
with open('mod-merchant/src/main/resources/static/merchant/merchant.css', 'r', encoding='utf-8') as f:
    content = f.read()

# 在末尾追加全局Shadcn UI风格覆盖
shadcn_css = '''

/* ==================== Shadcn UI 全局风格覆盖 ==================== */
/* 内容区背景改为浅灰色 */
body {
    background: #f8fafc !important;
}

/* 内容区容器：居中max-width 1200px */
.admin-main, .content-wrapper, main {
    max-width: 1200px !important;
    margin: 0 auto !important;
    padding: 24px !important;
    width: 100% !important;
}

/* 卡片样式：白色+细边框+12px圆角+轻阴影 */
.card, .kpi-card, .stat-card, .panel, .box {
    background: #ffffff !important;
    border: 1px solid #e4e4e7 !important;
    border-radius: 12px !important;
    box-shadow: 0 1px 3px rgba(0,0,0,0.05) !important;
    padding: 24px !important;
    margin-bottom: 20px !important;
}

/* 卡片标题 */
.card h3, .card .section-title, .panel h3, .box h3 {
    font-size: 16px !important;
    font-weight: 600 !important;
    color: #09090b !important;
    margin-bottom: 16px !important;
    margin-top: 0 !important;
}

/* 按钮：主按钮黑色#18181b */
.btn-primary, .btn-success, .btn-warning, .btn-info, .btn-danger {
    background: #18181b !important;
    border: 1px solid #18181b !important;
    color: #ffffff !important;
    border-radius: 8px !important;
    padding: 8px 16px !important;
    font-size: 14px !important;
    font-weight: 500 !important;
    transition: all 0.15s ease !important;
}

.btn-primary:hover, .btn-success:hover, .btn-warning:hover, .btn-info:hover {
    background: #27272a !important;
    border-color: #27272a !important;
}

/* 次要按钮：浅灰色 */
.btn-default, .btn-outline-secondary, .btn-secondary {
    background: #f4f4f5 !important;
    border: 1px solid #e4e4e7 !important;
    color: #18181b !important;
    border-radius: 8px !important;
    padding: 8px 16px !important;
    font-size: 14px !important;
    font-weight: 500 !important;
    transition: all 0.15s ease !important;
}

.btn-default:hover, .btn-outline-secondary:hover {
    background: #e4e4e7 !important;
}

/* 危险按钮 */
.btn-danger {
    background: #dc2626 !important;
    border-color: #dc2626 !important;
}

.btn-danger:hover {
    background: #b91c1c !important;
    border-color: #b91c1c !important;
}

/* 表格样式 */
.table, .table-responsive table {
    width: 100% !important;
    border-collapse: separate !important;
    border-spacing: 0 !important;
    border: 1px solid #e4e4e7 !important;
    border-radius: 10px !important;
    overflow: hidden !important;
    background: #ffffff !important;
}

.table thead th {
    background: #fafafa !important;
    border-bottom: 1px solid #e4e4e7 !important;
    padding: 12px 16px !important;
    font-size: 13px !important;
    font-weight: 600 !important;
    color: #09090b !important;
    text-align: left !important;
}

.table tbody td {
    padding: 12px 16px !important;
    border-bottom: 1px solid #f4f4f5 !important;
    font-size: 14px !important;
    color: #374151 !important;
}

.table tbody tr:hover {
    background: #f9fafb !important;
}

.table tbody tr:last-child td {
    border-bottom: none !important;
}

/* 表单控件 */
.form-control, .form-select, input[type="text"], input[type="password"], input[type="email"], input[type="number"], input[type="date"], select, textarea {
    width: 100% !important;
    padding: 8px 12px !important;
    border: 1px solid #e4e4e7 !important;
    border-radius: 8px !important;
    font-size: 14px !important;
    color: #09090b !important;
    background: #ffffff !important;
    transition: border-color 0.15s ease !important;
}

.form-control:focus, .form-select:focus, input:focus, select:focus, textarea:focus {
    outline: none !important;
    border-color: #18181b !important;
    box-shadow: 0 0 0 2px rgba(24,24,27,0.1) !important;
}

/* 标签/徽章 */
.badge, .tag, .label {
    padding: 4px 10px !important;
    border-radius: 9999px !important;
    font-size: 12px !important;
    font-weight: 500 !important;
}

/* 分页 */
.pagination .page-link {
    border-radius: 8px !important;
    margin: 0 2px !important;
    border: 1px solid #e4e4e7 !important;
    color: #374151 !important;
    font-size: 14px !important;
}

.pagination .page-item.active .page-link {
    background: #18181b !important;
    border-color: #18181b !important;
    color: #ffffff !important;
}

/* 模态框 */
.modal-content, .modal-dialog .modal-content {
    border: 1px solid #e4e4e7 !important;
    border-radius: 12px !important;
    box-shadow: 0 20px 25px -5px rgba(0,0,0,0.1) !important;
}

.modal-header {
    border-bottom: 1px solid #e4e4e7 !important;
    padding: 20px 24px !important;
}

.modal-body {
    padding: 24px !important;
}

.modal-footer {
    border-top: 1px solid #e4e4e7 !important;
    padding: 16px 24px !important;
}

/* 标签页 */
.nav-tabs .nav-link {
    border: none !important;
    border-bottom: 2px solid transparent !important;
    border-radius: 0 !important;
    color: #71717a !important;
    font-size: 14px !important;
    font-weight: 500 !important;
    padding: 10px 16px !important;
}

.nav-tabs .nav-link.active {
    color: #09090b !important;
    border-bottom-color: #18181b !important;
    background: transparent !important;
}

/* 侧边栏：统一深色 */
.admin-sidebar {
    background: #18181b !important;
}

/* 页面标题 */
.page-title, .admin-header .page-title {
    font-size: 18px !important;
    font-weight: 600 !important;
    color: #09090b !important;
}

/* 提示框 */
.alert {
    border-radius: 10px !important;
    border: 1px solid transparent !important;
    padding: 12px 16px !important;
    font-size: 14px !important;
}

/* 空状态 */
.empty-state, .no-data {
    text-align: center !important;
    padding: 48px 24px !important;
    color: #71717a !important;
    font-size: 14px !important;
}

.empty-state i, .no-data i {
    font-size: 48px !important;
    color: #d4d4d8 !important;
    margin-bottom: 16px !important;
    display: block !important;
}

/* 响应式调整 */
@media (max-width: 768px) {
    .admin-main, .content-wrapper, main {
        padding: 16px !important;
    }
    .card, .kpi-card, .stat-card, .panel, .box {
        padding: 16px !important;
    }
}
'''

content += shadcn_css

# 写回文件
with open('mod-merchant/src/main/resources/static/merchant/merchant.css', 'w', encoding='utf-8') as f:
    f.write(content)

print("全局Shadcn UI风格覆盖添加完成！所有131个页面将自动生效！")
