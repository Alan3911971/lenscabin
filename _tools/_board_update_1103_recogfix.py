# -*- coding: utf-8 -*-
"""2026-11-03 更正 LC-APP-AI-RECOG-FIX-1103：根因更正为模型通道，#196 代码已修"""
import json, io

p = r"\\DESKTOP-GGR22BK\lenscabin-platform\task_board.lenscabin.json"
d = json.load(io.open(p, encoding="utf-8"))
d["updated_at"] = "2026-11-03 11:50"

for t in d["tasks"]:
    if t.get("id") == "LC-APP-AI-RECOG-FIX-1103":
        t["title"] = "App 拍照识别修复：#196 假成功回读已修(d44173e)；#197 多模态模型通道待 SSH 诊断+编译部署"
        t["status"] = "in_progress"
        t["owner"] = "workbuddy-agent(architect)"
        t["updated"] = "2026-11-03 11:50"
        t["summary"] = (
            "更正诊断：绝对 URL（生产同款，公网200可达）也 AI_CALL_FAILED，且 10-21 app.js 注释证明当时 https 地址能识别"
            "→ 活跃根因是多模态模型通道（与 LC-AGENT-MODEL-TIER auto 档退化时间线吻合），非 URL；"
            "dataURL 10-21 实测失败（prescription_image 列爆），不做 base64。"
            "#196 假成功回读已修复提交（d44173e）。"
        )
        t["evidence"] = [
            "判别实验：清空测试草稿后 /recognize 用公网绝对 URL → 裸失败 AI模型调用失败（此前被旧草稿#2顶数伪装）",
            "10-21 在案：dataURL 失败字段全空；https 绝对地址成功 → 通道其后变更",
            "代码修复 d44173e：/recognize /text 校验 agentResp.success + 只认本次 draftId（draftByIdOf）",
            "复现记录与更正：坑 #196/#197（含 11:45 更正段）"
        ]
        t["decisions"] = [
            "不做 base64 改造（10-21 实测列爆失败；前端绝对 URL 方案当时已验证可行）",
            "修复范围收窄到 mod-merchant（坑 #196 可见性），通道诊断需 SSH 看 lc_ai_call_log.response_body + lc_saas_config ai.omniroute.*"
        ]
        t["remaining"] = [
            "SSH 查 lc_ai_call_log.response_body 定位多模态精确报错（网关/模型 vision 支持？auto 档路由？）",
            "本会话机器无 JDK/Maven/SSH 密钥：d44173e 需在 DESKTOP-GGR22BK 上编译（mvn -Pprod -pl mod-merchant -am，注意坑 #193 工作区并行 WIP：ContentPipelineService/ContentPipeline 有未提交改动）+ 部署 + 回归",
            "部署后回归：/recognize 失败应报「识别失败：...」而非「已识别，草稿#N」；通道修复后验光单真图识别出草稿"
        ]
        break

json.dump(d, io.open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("task updated")
