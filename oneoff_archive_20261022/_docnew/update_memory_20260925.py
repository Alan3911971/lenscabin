# -*- coding: utf-8 -*-
import json
p = r'D:\workspace-java\lenscabin-platform\shared-memory.json'
d = json.load(open(p, encoding='utf-8'))

d['updated'] = '2026-09-25 微信原生小程序 1.0.60：修复首页/商品白屏 + 头像授权上传后台档案闭环'

d['miniapp_20260925'] = {
    'version': '1.0.60（已 cli upload 成功，包 258.9KB/265126字节；线上 1.0.58、被驳回 1.0.59，版本号递增无倒退）',
    'appid': 'wx9f54c7127b829f57（LensCabin试镜舱）；小程序目录 lenscabin-miniapp；app.json urlCheck:false；apiBase 在 globalData.apiBase=https://lenscabin.com/api/v1（Console 脚本须用 getApp().globalData.apiBase）',
    'audit_reject_fix': {
        'issue': '2026-09-24 审核驳回：首页/商品等无法加载完整数据、白屏、报错',
        'root_cause': '装修接口 /store/decoration?storeId=1 返回200但 banners/brands/features/reviews 全空、showHot/showNew/showRecommend 全 false；index.js loadDecoration 只要 success 就用空数组覆盖内置默认 -> 大面积空白',
        'fix': 'loadDecoration 改为仅非空数组才覆盖对应字段、空数组保留内置默认；三 show 全 false/接口失败默认全显示；4处 unsplash 兜底图换站内 /uploads/titan_biz.jpg',
        'file': 'lenscabin-miniapp/pages/index/index.js'
    },
    'avatar_loop': {
        'flow': '先选头像(button open-type=chooseAvatar) -> wx.uploadFile 上传后端 -> 再授权手机号(button open-type=getPhoneNumber) -> 最后才提示登录成功；"我的"头像统一取后台档案 lc_user.avatar',
        'key_point': 'chooseAvatar 回调是设备本地临时路径(开发者工具 http://tmp/、真机 wxfile://)，不能直接存库，必须 wx.uploadFile 换后端 https URL',
        'endpoints': {
            'avatar_upload': 'POST /api/v1/wechat/avatar-upload（multipart file + formData.openid；file required=false，方法内先校验 openid 再校验 file；返回 {success,avatar,user}）',
            'mini_login': 'POST /api/v1/wechat/mini-login {code,storeId,avatar,nickName} -> {success,openid,userId,storeId,user}（user 字段为小写 nickname）',
            'mini_phone': 'POST /api/v1/wechat/mini-phone {code(getPhoneNumber 真机一次性),openid,storeId}',
            'update_nickname': 'POST /api/v1/wechat/update-nickname {openid,nickName}'
        },
        'backend': 'ApiWechatController.avatarUpload + WechatMiniProgramService.uploadAvatar（校验图片/5MB，存 avatars/yyyyMM/avatar_{userId}_{ts}.ext，拼 publicBaseUrl 返回并更新 lc_user.avatar；upload-dir=/www/wwwroot/lenscabin.com/uploads，公开前缀 https://lenscabin.com/uploads）',
        'verified_sample': 'user id=32 / openid ou2p3rMWX6CIQIi0IwJ3vx8MLtRbk / 昵称 头像闭环测试 / avatar https://lenscabin.com/uploads/avatars/202609/avatar_32_1790261285739.jpg（HTTP200, image/jpeg, 27200字节）',
        'status': '头像上传->保存->落库->URL可访问->我的页取后台头像 已真实接口端到端实测通过'
    },
    'tryon_login_fix': 'tryon.js onLoad 原校验 !userInfo.nickName，后端返回小写 nickname，导致已登录用户进 AI试戴被误弹授权；改为 !(userInfo.nickname||userInfo.nickName)。文件 lenscabin-miniapp/pages/tryon/tryon.js',
    'api_path_fix': {
        'product_detail': 'GET /api/v1/glasses/{id}（正确；错误 /glasses/frames/{id} 返回500）',
        'order_list': 'GET /api/v1/orders/list?page&limit&phone（正确；错误 /orders 返回500）'
    },
    'tryon_defaults': '试戴参数：性别男/女均不预选、年龄段默认成人(adult)、眼镜类型默认近视(myopia)',
    'five_tabs_verified': '首页完整无白屏；商品页11款搜索筛选正常；AI试戴正常(无误弹授权、默认值正确)；购物车空状态正常；我的页头像闭环正常',
    'env_limits': 'cu 自动化只能点原生 tabBar/IDE 原生按钮，无法向小程序 WebView 内容区合成点击(无 touch/tap)；getPhoneNumber 的 code 由微信客户端真机一次性生成无法伪造；微信公众平台网页提审复杂、渲染/截图通道不稳且需管理员扫码，最后提交审核交用户手动完成',
    'deploy': 'mod-site-api 已编译并两次部署生产（/opt/lenscabin/mod-site-api.jar，70684713字节，服务 active；旧版备份 .bak-20260924）',
    'pending': [
        '用户在小程序后台把开发版本 1.0.60 提交审核（勾选已阅读规则->下一步；建议上传首页->商品->试戴->我的完整录屏）',
        '真机点一次 getPhoneNumber 确认 mini-phone 能换到手机号',
        '审核通过、用户确认后：GitHub + NAS 双备份（github-remote skill）',
        '测试账号 id=32「头像闭环测试」为开发者工具测试数据，是否清理待用户决定'
    ]
}

json.dump(d, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('shared-memory updated; top-level keys =', len(d))
