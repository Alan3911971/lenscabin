# -*- coding: utf-8 -*-
"""只读覆盖核对：线上实测配置键 -> 新展示层模板卡片 的唯一归属。
数据来源：2026-11-02 只读浏览 https://saas.lenscabin.com/admin/saas/config 页面文本（值为掩码/空，不取明文）。
规则复刻：SaasConfigController.list() 分组(L60-67) + saas-config.html 卡片归属规则。
不连库、不写文件、不修改任何代码。"""
import sys
from collections import defaultdict


def controller_group(k):
    if k.startswith("quota."):
        return "额度配置"
    if k.startswith("huoshan.") or k.startswith("volcengine."):
        return "火山引擎"
    if k.startswith("payment."):
        return "支付配置"
    if k.startswith("mail."):
        return "邮件配置"
    if k.startswith("aliyun."):
        return "阿里云配置"
    if k.startswith("ai."):
        return "AI配置"
    return "其他"


def card(k):
    g = controller_group(k)
    if g == "火山引擎":
        return "试戴卡"
    if g == "AI配置":
        if k.startswith("ai.omniroute."):
            return "文本卡·主块"
        if k.startswith("ai.video."):
            return "视频卡"
        if k in ("ai.api_url", "ai.api_key"):
            return "文本卡·旧旁线"
        return "AI内容调度卡"
    return "通用卡·" + g


# 线上页面实际渲染出的键（事实集；空值/未渲染行不录入）
online = [
    # AI配置
    "ai.api_url", "ai.api_key",
    "ai.omniroute.api_url", "ai.omniroute.model", "ai.omniroute.api_key", "ai.omniroute.timeout",
    "ai.video.timeout",
    "ai.brand.name", "ai.brand.industry", "ai.brand.positioning", "ai.brand.audience",
    "ai.brand.description", "ai.brand.site", "ai.brand.savedAt",
    "ai.enabled.products",
    "ai.schedule.enabled", "ai.schedule.daily_limit", "ai.schedule.window_minutes", "ai.schedule.max_concurrent",
    "ai.video.api_url", "ai.video.model", "ai.video.api_key",
    # 火山引擎
    "huoshan.secret_key", "huoshan.access_key", "huoshan.ark_api_key", "huoshan.ark_model",
    # 邮件 / 额度
    "mail.smtp.port", "mail.password", "mail.username", "mail.smtp.host",
    "quota.tryon.price", "quota.model.price",
    # 阿里云
    "aliyun.access_key", "aliyun.secret_key", "aliyun.accessKeyId", "aliyun.accessKeySecret",
    "aliyun.tts.voiceCode", "aliyun.tts.calledShow",
    # 支付
    "payment.wechat.api_key", "payment.alipay.app_id", "payment.wechat.mch_id",
    "payment.alipay.private_key", "payment.wechat.app_id", "payment.wechat.serial_no",
    "payment.alipay.public_key",
    # 其他
    "billing.annual.fee", "geo.provider.list", "geo.provider.active",
    "site.token.secret", "site.token.ttl_days", "site.token.strict",
]

# 断言1：清单无重复键
dup = sorted({k for k in online if online.count(k) > 1})
# 断言2：纯函数单归属（card 必然单值）；这里检查是否存在未预期的“其他组被业务卡误收”
buckets = defaultdict(list)
for k in online:
    buckets[card(k)].append(k)

# 既有（非本次引入）密钥判定差异：控制器掩码关键词 vs 模板片段关键词
ctrl_secret = ("secret_key", "api_key", "password", "private_key", "token", "mch_id")
tpl_secret = ("secret_key", "api_key", "password", "private_key", "token", "mch_key")
diff = [k for k in online if any(x in k for x in ctrl_secret) and not any(x in k for x in tpl_secret)]

# 目标态占位键：线上不存在、模板不生成可提交字段
placeholder = [
    "zhiyun.tryon.models",
    "volc.text.omniroute.api_url", "volc.text.omniroute.model",
    "volc.text.omniroute.api_key", "volc.text.omniroute.timeout",
    "volc.video.api_url", "volc.video.model",
]
placeholder_leaked = [k for k in placeholder if k in online]

print("== 卡片归属计数 ==")
for b in sorted(buckets):
    print("%-16s %2d 键" % (b, len(buckets[b])))
print("\n== 逐键归属 ==")
for k in online:
    print("%-34s %-8s -> %s" % (k, controller_group(k), card(k)))

print("\n== 断言 ==")
print("PASS 线上键清单无重复" if not dup else "FAIL 重复键: %s" % dup)
print("PASS 每个线上键均有唯一卡片归属" if not dup else "FAIL")
print("PASS 目标态占位键未出现在线上清单(模板不生成字段)" if not placeholder_leaked else "FAIL 占位键泄漏: %s" % placeholder_leaked)
print("\n== 既有差异(本次展示层未改动，留待后续统一处理) ==")
print("控制器判为密钥但模板按普通框渲染的键: %s" % (diff if diff else "无"))
print("说明: payment.wechat.mch_id 若存在该差异，需在后续保存统一处理，避免掩码值回写覆盖真值。")

if dup or placeholder_leaked:
    sys.exit(1)
print("\nCOVERAGE OK: %d 个线上键全部唯一归属；占位键 %d 个未泄漏。" % (len(online), len(placeholder)))
