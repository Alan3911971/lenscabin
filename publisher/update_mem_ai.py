# -*- coding: utf-8 -*-
"""向 shared-memory.json 追加 AI 内容生产体系段"""
import json, io

p = r"D:\workspace-java\lenscabin-platform\shared-memory.json"
with io.open(p, 'r', encoding='utf-8') as f:
    d = json.load(f)

d['ai_content_system_20260918'] = {
    "updated": "2026-09-18",
    "platform_accounts": {
        "page": "/merchant/platform-accounts",
        "platforms": ["DOUYIN=抖音", "KUAISHOU=快手", "XIAOHONGSHU=小红书", "BILIBILI=哔哩哔哩", "TOUTIAO=头条号", "CHANNELS=视频号"],
        "bind_method": "scan_bind.py Playwright 扫码授权，登录态存 profiles/{平台}.json，POST bind-scan 写库",
        "login_ttl_days": 7,
        "table": "lc_platform_account (last_active_at)",
        "status": "6 平台全部 ACTIVE（2026-09-18）"
    },
    "content_pipeline": {
        "page": "/merchant/ai/pipeline",
        "steps": ["选题策划", "标题生成", "正文创作", "视频脚本", "发布优化"],
        "modes": {"STEP_REVIEW": "分步审核", "FINAL_REVIEW": "最后审核"},
        "ui_20260918": "详情页左侧竖排步骤导航+右侧内容面板+列表进度条",
        "ai_backend": "OmniRoute high-availability (lingdie.com:20128)，失败3次重试",
        "known_issue": "OmniRoute 不稳定会返回空导致任务失败，恢复后重跑即可"
    },
    "video_generation": {
        "model": "doubao-seedance-2-0-260128",
        "audio": "支持（2.0 才支持 generate_audio；1.0 pro 不支持会无声）",
        "api": "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks",
        "api_key": "ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6",
        "config_key": "lc_saas_config ai.video.model"
    },
    "publisher": {
        "dir": "/opt/lenscabin-ai-publisher/",
        "main": "main.py（heartbeat 刷新登录态）",
        "scan": "scan_bind.py",
        "agents": "agents/video_account.py 可用；其余平台 _PendingAgent"
    },
    "omniroute": {
        "api_url": "http://lingdie.com:20128/v1/chat/completions",
        "model": "high-availability",
        "api_key": "sk-d57065a6f41ca163-3c5bc7-a476a3b5",
        "key_source": "NAS 192.168.31.228 (alan/Su001912)"
    },
    "wechat_staff": {
        "page": "/merchant/wx-binding",
        "appid": "wx05a588674344ed25",
        "secret": "8fbca968c12bbbabb0cfb013189155ae",
        "callback": "https://sj.lenscabin.com/merchant/api/wx/callback?storeId=1"
    },
    "todo": [
        "发布执行器补全 5 平台 Agent（抖音/快手/小红书/B站/头条）",
        "扩展平台接入（蚁小二 40+：百家号/微博/知乎等）",
        "技能配置迁移数据库 + 技能组合功能",
        "流水线 UI 改版后实测一条全自动任务到发布"
    ]
}

with io.open(p, 'w', encoding='utf-8') as f:
    json.dump(d, f, ensure_ascii=False, indent=2)
print("OK keys:", len(d))
print("added:", 'ai_content_system_20260918' in d)
