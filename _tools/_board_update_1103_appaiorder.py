# -*- coding: utf-8 -*-
"""2026-11-03 App 开单助手验收：任务板追加 2 条 + 重跑面板生成"""
import json, io, sys

p = r"\\DESKTOP-GGR22BK\lenscabin-platform\task_board.lenscabin.json"
d = json.load(io.open(p, encoding="utf-8"))
d["updated_at"] = "2026-11-03 12:15"

d["tasks"].append({
    "id": "LC-APP-AIORDER-ACCEPT-1103",
    "title": "试镜舱店员端 App 开单助手全链路验收（公网探针）——文字链路全绿，拍照识别揪出 2 个 P1",
    "status": "done",
    "owner": "workbuddy-agent(architect)",
    "updated": "2026-11-03 12:15",
    "summary": "开单助手 10-22 已全量上线；本轮公网 HTTPS 探针验收：登录/商品池/草稿/文字识别落库/Stage1 预检/Stage2 门禁全绿，测试草稿 #1#2 已驳回清理归零。",
    "evidence": [
        "登录 li/123123 token ✓；/app/products 分组正确（frames 含 id=1，10-22 三级判定在线）",
        "/ai/text 真调 LLM：张伟草稿 #2 落库，处方全 null 不猜测",
        "Stage1 预检：商品资料匹配(id=2/id=12带spec)、会员命中、缺项「验光处方」、套餐优先命中(测试套餐A 450省36)、券/余额只读",
        "Stage2 门禁：finalConfirm 缺处方正确拒绝且未建单",
        "数据卫生：sjdz/admin321 后台会话 drafts/audit REJECT，草稿 #1(王芳遗留)+#2 归零",
        "详情见共享记忆 [2026-11-03 12:10] 节 + 坑 #196/#197"
    ],
    "decisions": [
        "本会话机器无 tycloud SSH 密钥（规矩 240 的 config 在 DESKTOP-GGR22BK），验收全走公网探针+后台会话",
        "真实建单/收款/回调不复测：无清库能力，宁缺勿污（10-22 T2/T7 已全绿）"
    ],
    "remaining": [
        "2 个 P1 待修 → LC-APP-AI-RECOG-FIX-1103",
        "多模态精确失败原因待 lc_ai_call_log（需 SSH）"
    ]
})

d["tasks"].append({
    "id": "LC-APP-AI-RECOG-FIX-1103",
    "title": "App 拍照识别断链修复：图片 base64 自包含 + /recognize /text 假成功回读修正（待授权编译部署）",
    "status": "pending",
    "owner": "",
    "updated": "2026-11-03 12:15",
    "summary": "坑 #197：callOmniRouteApiWithImages 把相对路径 imageUrl 原样透传外部模型，拍照识别必败（绝对 URL 也失败，疑有第二断点，lc_ai_call_log 可判）。坑 #196：/recognize /text 不校验 agentResp.success，回读最新 PENDING 草稿当本次结果，失败被旧草稿伪装成功。",
    "evidence": [
        "复现：验光单测试图（相对+绝对URL）识别均无新草稿，返回旧草稿 #2 报「已识别」",
        "对照：/ai/text 同配额同网关完全正常 ⇒ 断点在多模态分支",
        "代码实证：ModelRouterService.callOmniRouteApiWithImages 原样透传 image_url.url；MerchantAppAiController.recognize/text 无 success 检查"
    ],
    "decisions": [
        "修法：图片读本地 aiUploadDir 转 base64 data URL（自包含）；回读前必须校验 agentResp.success，无新草稿如实报失败",
        "两处必须一起修，只修图片不修回读仍会被旧草稿掩盖"
    ],
    "remaining": [
        "先 SSH 查 lc_ai_call_log.response_body 定位多模态精确报错（网关/模型 vision 支持）再动手",
        "涉及 mod-merchant/mod-saas-core 编译部署，待用户授权"
    ]
})

json.dump(d, io.open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("board updated, tasks =", len(d["tasks"]))
