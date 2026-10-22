# -*- coding: utf-8 -*-
# 修复 login.js 手机号绑定失败分支：检测"验证"关键词 -> 引导手机号验证码登录
p = r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\login\login.js'
with open(p, encoding='utf-8') as f:
    c = f.read()

old = """          console.log('手机号绑定失败:', res.data && res.data.error);
          wx.showToast({ title: '登录成功（手机号绑定失败）', icon: 'none' });
          that.goBack();"""

new = """          console.log('手机号绑定失败:', res.data && res.data.error);
          var errMsg = (res.data && res.data.error) || '';
          if (errMsg.indexOf('验证') >= 0) {
            that.setData({ logging: false, loginType: 'phone' });
            wx.showModal({
              title: '手机号需短信验证',
              content: '该手机号在微信侧需要短信验证，请使用「手机号验证码」方式登录。',
              showCancel: false,
              confirmText: '知道了'
            });
          } else {
            wx.showToast({ title: '登录成功（手机号绑定失败）', icon: 'none' });
            that.goBack();
          }"""

if old in c:
    c = c.replace(old, new)
    with open(p, 'w', encoding='utf-8', newline='') as f:
        f.write(c)
    print('REPLACED')
else:
    print('NOT_FOUND')
