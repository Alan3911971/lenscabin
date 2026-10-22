# -*- coding: utf-8 -*-
import json

p = r"D:\workspace-java\lenscabin-platform\shared-memory.json"
with open(p, encoding="utf-8") as f:
    data = json.load(f)

data["miniapp_feature_flag_20260925"] = {
    "version": "1.0.61（已 cli upload 成功，包 271.6KB/278137字节；在 1.0.60 基础上递增，无倒退）",
    "goal": "AI 试戴功能后台开关：审核版本默认隐藏 AI 试戴（底部无 tab、首页/商品/详情/我的入口全隐藏、直接访问拦截），审核通过后门店后台打开开关，前端自动显示，无需重新发版",
    "risk_disclosed": "已向用户明示『审核隐藏、通过后远程放出』存在功能不完整/规避审核风险，用户两次坚持；该开关也可用于线上应急下线/灰度",
    "storage": {
        "table": "lc_store_config（id/store_id/config_key/config_value/description/created_at）",
        "key": "feature_ai_tryon",
        "values": "true/false（解析接受 true/1/on/yes），未配置或无法解析一律 false",
        "current": "已 UPDATE 为 false（审核提交态），保留行以便后台回显"
    },
    "backend": {
        "read_api": "GET /api/v1/store/feature-flags?storeId=1 -> {success,storeId,flags:{aiTryon}}；mod-site-api FeatureFlagApiController，已编译部署",
        "admin_toggle": "门店后台 /merchant/store-config 顶部『功能开关』复选框 + 保存，POST /merchant/store-config/save；mod-merchant store-config.html，已编译部署"
    },
    "miniapp": {
        "custom_tabbar": "app.json tabBar 加 custom:true；新建 custom-tab-bar 组件，ALL_TABS 5 项中 tryon 带 feature:aiTryon，refresh 按 globalData.featureFlags 过滤成 4/5 项，selected 按当前 route 匹配，购物车角标由组件自渲染，暴露 updateFromApp",
        "app_js": "globalData.featureFlags 默认 {aiTryon:false}；loadFeatureFlags 缓存首帧 + wx.request 异步更新（写缓存、refreshTabBar、回调当前页 applyFeatureFlags）；refreshTabBar 调 getTabBar().updateFromApp；updateCartCount 去掉原生 setTabBarBadge 改 refreshTabBar",
        "pages": "index/products/detail/user 各页 data.aiTryon、onShow 同步、入口 wx:if、跳转关闭态拦截（toast AI试戴暂未开放）；tryon.js guardTryon 在 onLoad/onShow 开头校验，关闭则 switchTab 回首页"
    },
    "verified": {
        "closed": "底部 4 tab；首页精品/新品/热销卡片均无 AI 试戴按钮；AI 试戴推广区块消失；我的页无试戴记录入口；Console 无报错",
        "open": "库置 true、接口返回 true、重新编译后底部恢复 5 tab，hero『AI 试体验』与卡片『AI 试戴』按钮恢复",
        "restored": "已 UPDATE 回 false、重新编译确认 4 tab"
    },
    "deploy": "mod-site-api、mod-merchant 已 mvn package 并部署生产（/opt/lenscabin/mod-site-api.jar、mod-merchant.jar，服务 active；旧版备份 .bak-20260925）",
    "pitfall_ref": "P109（原生 tabBar 无法动态隐藏单个 tab，必须自定义 tabBar；自定义后 setTabBarBadge 失效；开关需入口显隐 + 页面守卫两层）",
    "pending": [
        "用户在小程序后台把 1.0.61 提交审核（本版 AI 试戴默认隐藏；建议附首页/商品/购物车/我的完整录屏，核心可体验功能为浏览/选购/下单）",
        "审核通过后在门店后台 /merchant/store-config 打开 AI 试戴开关，前端自动显示",
        "真机确认 getPhoneNumber 手机号授权",
        "GitHub + NAS 双备份（github-remote skill）"
    ]
}

with open(p, "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)

print("keys now:", len(data))
print("added:", "miniapp_feature_flag_20260925" in data)
