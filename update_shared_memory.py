# -*- coding: utf-8 -*-
import json
p = 'shared-memory.json'
d = json.load(open(p, encoding='utf-8'))
seg = d.setdefault('miniapp_20260918', {})
seg['login_beautify_and_phone'] = {
    'status': 'DONE',
    'action': '登录页美化: 品牌视觉图(蓝紫渐变+悬浮眼镜, 1024x1536)上传 /uploads/login_bg.jpg; login.wxml/wxss 重写为深色渐变背景+玻璃拟态logo+白色圆角悬浮操作面板, 微信一键登录+手机号快捷登录两个按钮',
    'phone_auth': '新增 POST /api/v1/wechat/mini-phone {code(getPhoneNumber),openid,storeId} -> 后端调 getuserphonenumber 换手机号 -> 更新 User.phone; 前端 onGetPhone: 先 mini-login 拿 openid 再绑手机号, 成功回跳原页面',
    'deploy': 'mod-site-api 新jar已部署(pid 4108861, 8081 正常); 接口验证 400 code不能为空 = 生效',
    'note': '部署日志发现 10:52-10:57 有多次并发启动尝试(其他worker也在部署site-api, 均端口占用失败) - 多AI打架待规范; 当前进程4108861为新版本',
    'git_commit': 'dadd0f9',
    'git_backup': 'NAS 912102f..dadd0f9 OK; GitHub 443 仍不通(累计欠账: 912102f, dadd0f9 待补)'
}
json.dump(d, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('updated')
