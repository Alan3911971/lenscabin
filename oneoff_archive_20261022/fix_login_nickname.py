# -*- coding: utf-8 -*-
# 按微信最新规则修复登录流程：加昵称输入（input nickname）+ 头像登录后立即上传
import io

def patch(path, pairs):
    with open(path, encoding='utf-8') as f:
        c = f.read()
    for old, new in pairs:
        if old not in c:
            print('NOT_FOUND in', path, ':', old[:60])
            return False
        c = c.replace(old, new, 1)
    with open(path, 'w', encoding='utf-8', newline='') as f:
        f.write(c)
    print('PATCHED', path)
    return True

js = r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\login\login.js'
wxml = r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\login\login.wxml'

# 1) data 加 nickName
patch(js, [(
"""    hasAuthorizedProfile: false,
    authAvatar: '',""",
"""    hasAuthorizedProfile: false,
    authAvatar: '',
    nickName: '',"""
)])

# 2) 加 onNicknameInput 方法（checkAgree 前）
patch(js, [(
"""  // 校验是否已勾选同意用户协议和隐私政策
  checkAgree() {""",
"""  // 昵称输入（input type=nickname，可自动使用微信昵称）
  onNicknameInput(e) {
    this.setData({ nickName: e.detail.value || '' });
  },

  // 校验是否已勾选同意用户协议和隐私政策
  checkAgree() {"""
)])

# 3) onGetPhone 的 mini-login 带昵称
patch(js, [(
"""                data: { code: loginRes.code, storeId: app.globalData.storeId || 1 },""",
"""                data: { code: loginRes.code, storeId: app.globalData.storeId || 1, nickName: that.data.nickName || '' },"""
)])

# 4) mini-login 成功后立即上传头像（登录态已有，不等手机号绑定）
patch(js, [(
"""              // 2. 绑定手机号
              that.bindPhoneNumber(phoneCode, openid);""",
"""              // 2. 若已选头像，立即上传（登录态已建立）
              if (that.data.authAvatar) {
                wx.uploadFile({
                  url: app.globalData.apiBase + '/wechat/avatar-upload',
                  filePath: that.data.authAvatar,
                  name: 'file',
                  formData: { openid: openid },
                  success: function(upRes) {
                    try {
                      var up = JSON.parse(upRes.data);
                      if (up.success && up.user) {
                        var u2 = up.user;
                        app.globalData.userInfo = u2;
                        wx.setStorageSync('userInfo', u2);
                      }
                    } catch (err) {}
                  },
                  fail: function() {}
                });
              }
              // 3. 绑定手机号
              that.bindPhoneNumber(phoneCode, openid);"""
)])

# 5) wxml 头像按钮下加昵称输入
patch(wxml, [(
"""    <button wx:if="{{loginType === 'wechat' && !authAvatar}}" class="btn-primary wechat-btn" open-type="chooseAvatar" bindchooseavatar="onChooseAvatar" loading="{{logging}}" disabled="{{logging}}">
      <text class="btn-icon">💬</text>
      <text>一键授权头像</text>
    </button>""",
"""    <button wx:if="{{loginType === 'wechat' && !authAvatar}}" class="btn-primary wechat-btn" open-type="chooseAvatar" bindchooseavatar="onChooseAvatar" loading="{{logging}}" disabled="{{logging}}">
      <text class="btn-icon">💬</text>
      <text>一键授权头像</text>
    </button>
    <input wx:if="{{loginType === 'wechat' && !authAvatar}}" class="login-input nickname-input" type="nickname" placeholder="点击输入昵称（可自动使用微信昵称）" value="{{nickName}}" bindinput="onNicknameInput" />"""
)])
print('ALL_DONE')
