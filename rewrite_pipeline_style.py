# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 重写整个style部分
old_style = '''    <style>
        /* Shadcn UI 风格 */
        .workbench-container { 
            padding: 24px 32px; 
            background: #f8fafc; 
            min-height: calc(100vh - 60px);
            width: 100%;
        }
        
        .card { 
            background: #ffffff !important; 
            border: 1px solid #e2e8f0 !important; 
            border-radius: 12px !important; 
            padding: 24px !important; 
            margin-bottom: 20px !important; 
            box-shadow: 0 1px 3px rgba(0,0,0,0.1) !important; 
        }

        /* 页面标题 */
        .page-header { margin-bottom: 32px; }
        .page-title { font-size: 24px; font-weight: 700; color: #0f172a; letter-spacing: -0.025em; line-height: 1.2; }
        .page-description { font-size: 15px; color: #64748b; margin-top: 8px; line-height: 1.5; }

        .section-title { font-size: 20px; font-weight: 600; color: #0f172a; letter-spacing: -0.025em; margin-bottom: 20px; display: flex; align-items: center; gap: 8px; }

        /* ===== 创建任务 ===== */
        .mode-selector { display: flex; gap: 14px; margin: 14px 0; }
        .mode-card { 
            flex: 1; 
            padding: 20px; 
            border: 1px solid #e2e8f0; 
            border-radius: 10px; 
            cursor: pointer; 
            transition: all 0.2s; 
            display: flex; 
            align-items: center; 
            gap: 16px; 
            background: #f8fafc;
        }
        .mode-card:hover { border-color: #3b82f6; }
        .mode-card.active { border-color: #3b82f6; background: rgba(59, 130, 246, 0.05); }
        .mode-card .mode-icon { font-size: 32px; }
        .mode-card .mode-title { font-size: 16px; font-weight: 600; margin-bottom: 4px; color: #0f172a; }
        .mode-card .mode-desc { font-size: 13px; color: #64748b; }

        .form-group { margin-bottom: 16px; }
        .form-group label { display: block; font-size: 14px; font-weight: 600; margin-bottom: 8px; color: #0f172a; }
        .form-group textarea { 
            width: 100%; 
            padding: 12px; 
            border: 1px solid #e2e8f0; 
            border-radius: 8px; 
            font-size: 14px; 
            resize: vertical; 
            min-height: 90px; 
            background: #f8fafc;
        }
        .form-group textarea:focus { outline: none; border-color: #3b82f6; }

        .btn { 
            padding: 10px 24px; 
            border: none; 
            border-radius: 8px; 
            font-size: 14px; 
            font-weight: 600; 
            cursor: pointer; 
            transition: all 0.2s;
            display: inline-flex;
            align-items: center;
            gap: 6px;
        }
        .btn-primary { background: #3b82f6; color: #fff; }
        .btn-primary:hover { background: #2563eb; }
        .btn-success { background: #22c55e; color: #fff; }
        .btn-danger { background: #ef4444; color: #fff; }
        .btn-default { background: #f1f5f9; color: #0f172a; }
        .btn-warning { background: #eab308; color: #fff; }
        .btn:disabled { opacity: 0.5; cursor: not-allowed; }

        /* ===== 任务列表 ===== */
        .task-item { 
            padding: 16px 20px; 
            border: 1px solid #e2e8f0; 
            border-radius: 10px; 
            margin-bottom: 10px; 
            cursor: pointer; 
            transition: all 0.2s; 
            background: #ffffff;
            line-height: 1.6;
        }
        .task-item:hover { border-color: #3b82f6; box-shadow: 0 2px 8px rgba(59, 130, 246, 0.1); }
        .task-item .task-title { font-size: 16px; font-weight: 600; margin-bottom: 8px; color: #0f172a; }
        .task-item .task-meta { display: flex; align-items: center; gap: 16px; font-size: 13px; color: #64748b; flex-wrap: wrap; }
        .task-status { padding: 4px 12px; border-radius: 6px; font-size: 12px; font-weight: 600; }
        .status-PENDING { background: #f1f5f9; color: #64748b; }
        .status-RUNNING { background: rgba(59, 130, 246, 0.1); color: #3b82f6; }
        .status-REVIEW { background: rgba(234, 179, 8, 0.1); color: #eab308; }
        .status-COMPLETED { background: rgba(34, 197, 94, 0.1); color: #22c55e; }
        .status-FAILED { background: rgba(239, 68, 68, 0.1); color: #ef4444; }

        /* ===== 任务详情 ===== */
        .detail-header { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 24px; }
        .detail-title { font-size: 22px; font-weight: 700; color: #0f172a; margin-bottom: 8px; }
        .detail-meta { font-size: 14px; color: #64748b; }

        .detail-body { display: flex; gap: 24px; }
        .detail-side { width: 220px; flex-shrink: 0; }
        .detail-main { flex: 1; min-width: 0; }

        .step-nav { 
            background: #f8fafc; 
            border: 1px solid #e2e8f0; 
            border-radius: 10px; 
            padding: 16px; 
        }
        .step-nav-item { 
            display: flex; 
            align-items: center; 
            gap: 12px; 
            padding: 12px; 
            border-radius: 8px; 
            margin-bottom: 8px; 
            cursor: pointer; 
            transition: all 0.2s;
        }
        .step-nav-item:hover { background: rgba(59, 130, 246, 0.05); }
        .step-nav-item.current { background: #3b82f6; }
        .step-nav-item.done .step-no { background: #22c55e; color: #fff; }
        .step-nav-item.review .step-no { background: #eab308; color: #fff; }
        .step-no { 
            width: 28px; 
            height: 28px; 
            border-radius: 50%; 
            background: #e2e8f0; 
            color: #64748b; 
            display: flex; 
            align-items: center; 
            justify-content: center; 
            font-size: 13px; 
            font-weight: 600; 
            flex-shrink: 0; 
        }
        .step-nav-item.current .step-no { background: #fff; color: #3b82f6; }
        .step-name { font-size: 14px; font-weight: 600; color: #0f172a; }
        .step-nav-item.current .step-name { color: #fff; }
        .step-state { font-size: 12px; color: #64748b; margin-left: auto; }
        .step-nav-item.current .step-state { color: rgba(255,255,255,0.8); }

        .content-box { 
            background: #f8fafc; 
            border: 1px solid #e2e8f0; 
            border-radius: 8px; 
            padding: 20px; 
            margin: 16px 0; 
            white-space: pre-wrap; 
            font-size: 14px; 
            line-height: 1.8; 
            max-height: 460px; 
            overflow-y: auto; 
        }
        .action-bar { display: flex; gap: 12px; margin-top: 20px; flex-wrap: wrap; align-items: center; }

        .empty-state { text-align: center; padding: 60px 20px; color: #64748b; }
        .empty-state i { font-size: 64px; margin-bottom: 16px; opacity: 0.3; }
        .loading { text-align: center; padding: 40px; color: #3b82f6; }
        .loading i { font-size: 32px; animation: spin 1s linear infinite; }
        @keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }

        .video-box { background: #000; border-radius: 10px; overflow: hidden; max-width: 400px; margin: 16px 0; }
        .video-box video { width: 100%; display: block; }

        @media (max-width: 860px) {
            .detail-body { flex-direction: column; }
            .detail-side { width: 100%; position: static; display: flex; flex-wrap: wrap; gap: 8px; }
            .step-nav-item { flex: 1 1 44%; margin-bottom: 0; }
        }
    </style>'''

new_style = '''    <style>
        /* Shadcn UI 风格 - 简洁专业 */
        * { box-sizing: border-box; }
        
        .workbench-container { 
            padding: 0; 
            background: transparent; 
            min-height: calc(100vh - 60px);
            width: 100%;
        }
        
        .card { 
            background: #ffffff !important; 
            border: 1px solid #e4e4e7 !important; 
            border-radius: 8px !important; 
            padding: 24px !important; 
            margin-bottom: 16px !important; 
            box-shadow: 0 1px 2px 0 rgba(0, 0, 0, 0.05) !important; 
        }

        /* 页面标题 */
        .page-header { margin-bottom: 24px; }
        .page-title { font-size: 22px; font-weight: 600; color: #09090b; letter-spacing: -0.025em; line-height: 1.2; margin: 0; }
        .page-description { font-size: 14px; color: #71717a; margin-top: 4px; line-height: 1.5; margin: 4px 0 0 0; }

        .section-title { font-size: 16px; font-weight: 600; color: #09090b; letter-spacing: -0.025em; margin-bottom: 16px; display: flex; align-items: center; gap: 8px; margin-top: 0; }

        /* ===== 创建任务 ===== */
        .mode-selector { display: flex; gap: 12px; margin: 12px 0; }
        .mode-card { 
            flex: 1; 
            padding: 16px; 
            border: 1px solid #e4e4e7; 
            border-radius: 8px; 
            cursor: pointer; 
            transition: all 0.15s ease; 
            display: flex; 
            align-items: center; 
            gap: 12px; 
            background: #ffffff;
        }
        .mode-card:hover { border-color: #d4d4d8; }
        .mode-card.active { border-color: #18181b; background: #fafafa; }
        .mode-card .mode-icon { font-size: 24px; }
        .mode-card .mode-title { font-size: 14px; font-weight: 600; margin-bottom: 2px; color: #09090b; }
        .mode-card .mode-desc { font-size: 12px; color: #71717a; margin: 0; }

        .form-group { margin-bottom: 16px; }
        .form-group label { display: block; font-size: 13px; font-weight: 500; margin-bottom: 6px; color: #09090b; }
        .form-group textarea { 
            width: 100%; 
            padding: 10px 12px; 
            border: 1px solid #e4e4e7; 
            border-radius: 6px; 
            font-size: 14px; 
            resize: vertical; 
            min-height: 80px; 
            background: #ffffff;
            color: #09090b;
        }
        .form-group textarea:focus { outline: none; border-color: #18181b; box-shadow: 0 0 0 2px rgba(0,0,0,0.05); }

        .btn { 
            padding: 8px 16px; 
            border: 1px solid transparent;
            border-radius: 6px; 
            font-size: 13px; 
            font-weight: 500; 
            cursor: pointer; 
            transition: all 0.15s ease;
            display: inline-flex;
            align-items: center;
            gap: 6px;
            justify-content: center;
        }
        .btn-primary { background: #18181b; color: #fafafa; }
        .btn-primary:hover { background: #27272a; }
        .btn-success { background: #16a34a; color: #fff; }
        .btn-danger { background: #dc2626; color: #fff; }
        .btn-default { background: #ffffff; color: #09090b; border: 1px solid #e4e4e7; }
        .btn-default:hover { background: #fafafa; }
        .btn-warning { background: #ca8a04; color: #fff; }
        .btn:disabled { opacity: 0.5; cursor: not-allowed; }

        /* ===== 任务列表 ===== */
        .task-item { 
            padding: 14px 16px; 
            border: 1px solid #e4e4e7; 
            border-radius: 6px; 
            margin-bottom: 8px; 
            cursor: pointer; 
            transition: all 0.15s ease; 
            background: #ffffff;
            line-height: 1.5;
        }
        .task-item:hover { border-color: #d4d4d8; }
        .task-item .task-title { font-size: 14px; font-weight: 500; margin-bottom: 6px; color: #09090b; margin-top: 0; }
        .task-item .task-meta { display: flex; align-items: center; gap: 12px; font-size: 12px; color: #71717a; flex-wrap: wrap; }
        .task-status { padding: 2px 8px; border-radius: 9999px; font-size: 11px; font-weight: 500; }
        .status-PENDING { background: #f4f4f5; color: #71717a; }
        .status-RUNNING { background: #dbeafe; color: #2563eb; }
        .status-REVIEW { background: #fef3c7; color: #d97706; }
        .status-COMPLETED { background: #dcfce7; color: #16a34a; }
        .status-FAILED { background: #fee2e2; color: #dc2626; }

        /* ===== 任务详情 ===== */
        .detail-header { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 20px; }
        .detail-title { font-size: 18px; font-weight: 600; color: #09090b; margin-bottom: 4px; margin-top: 0; }
        .detail-meta { font-size: 13px; color: #71717a; }

        .detail-body { display: flex; gap: 20px; }
        .detail-side { width: 200px; flex-shrink: 0; }
        .detail-main { flex: 1; min-width: 0; }

        .step-nav { 
            background: #fafafa; 
            border: 1px solid #e4e4e7; 
            border-radius: 6px; 
            padding: 12px; 
        }
        .step-nav-item { 
            display: flex; 
            align-items: center; 
            gap: 10px; 
            padding: 10px; 
            border-radius: 6px; 
            margin-bottom: 4px; 
            cursor: pointer; 
            transition: all 0.15s ease;
        }
        .step-nav-item:hover { background: #f4f4f5; }
        .step-nav-item.current { background: #18181b; }
        .step-nav-item.done .step-no { background: #16a34a; color: #fff; }
        .step-nav-item.review .step-no { background: #ca8a04; color: #fff; }
        .step-no { 
            width: 24px; 
            height: 24px; 
            border-radius: 50%; 
            background: #e4e4e7; 
            color: #71717a; 
            display: flex; 
            align-items: center; 
            justify-content: center; 
            font-size: 12px; 
            font-weight: 600; 
            flex-shrink: 0; 
        }
        .step-nav-item.current .step-no { background: #fff; color: #18181b; }
        .step-name { font-size: 13px; font-weight: 500; color: #09090b; }
        .step-nav-item.current .step-name { color: #fff; }
        .step-state { font-size: 11px; color: #71717a; margin-left: auto; }
        .step-nav-item.current .step-state { color: rgba(255,255,255,0.8); }

        .content-box { 
            background: #fafafa; 
            border: 1px solid #e4e4e7; 
            border-radius: 6px; 
            padding: 16px; 
            margin: 12px 0; 
            white-space: pre-wrap; 
            font-size: 13px; 
            line-height: 1.7; 
            max-height: 420px; 
            overflow-y: auto; 
        }
        .action-bar { display: flex; gap: 8px; margin-top: 16px; flex-wrap: wrap; align-items: center; }

        .empty-state { text-align: center; padding: 48px 20px; color: #71717a; }
        .empty-state i { font-size: 48px; margin-bottom: 12px; opacity: 0.3; }
        .loading { text-align: center; padding: 32px; color: #18181b; }
        .loading i { font-size: 24px; animation: spin 1s linear infinite; }
        @keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }

        .video-box { background: #000; border-radius: 6px; overflow: hidden; max-width: 360px; margin: 12px 0; }
        .video-box video { width: 100%; display: block; }

        @media (max-width: 860px) {
            .detail-body { flex-direction: column; }
            .detail-side { width: 100%; position: static; display: flex; flex-wrap: wrap; gap: 8px; }
            .step-nav-item { flex: 1 1 44%; margin-bottom: 0; }
        }
    </style>'''

content = content.replace(old_style, new_style)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已完全重写样式，采用Shadcn UI简洁专业风格')
