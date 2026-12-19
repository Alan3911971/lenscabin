# -*- coding: utf-8 -*-
import io

def patch(path, pairs):
    with open(path, encoding='utf-8') as f:
        c = f.read()
    for old, new in pairs:
        if old not in c:
            print('NOT_FOUND:', old[:60])
            continue
        c = c.replace(old, new, 1)
    with open(path, 'w', encoding='utf-8', newline='') as f:
        f.write(c)
    print('PATCHED:', path)

# 1) app.json 注册 wallet-detail 页面
patch(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\app.json', [(
'''    "pages/login/login"
  ],''',
'''    "pages/login/login",
    "pages/wallet-detail/wallet-detail"
  ],'''
)])

# 2) user.wxml 钱包卡三个 item 加点击
patch(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\user\user.wxml', [(
'''    <view class="wallet-item">
      <text class="wallet-num">¥{{cashBalance}}</text>
      <text class="wallet-label">现金余额</text>
    </view>''',
'''    <view class="wallet-item" bindtap="goWalletDetail" data-type="cash">
      <text class="wallet-num">¥{{cashBalance}}</text>
      <text class="wallet-label">现金余额 ›</text>
    </view>'''
), (
'''    <view class="wallet-item">
      <text class="wallet-num">¥{{bonusBalance}}</text>
      <text class="wallet-label">奖励金</text>
    </view>''',
'''    <view class="wallet-item" bindtap="goWalletDetail" data-type="bonus">
      <text class="wallet-num">¥{{bonusBalance}}</text>
      <text class="wallet-label">奖励金 ›</text>
    </view>'''
), (
'''    <view class="wallet-item">
      <text class="wallet-num">{{points}}</text>
      <text class="wallet-label">积分</text>
    </view>''',
'''    <view class="wallet-item" bindtap="goWalletDetail" data-type="points">
      <text class="wallet-num">{{points}}</text>
      <text class="wallet-label">积分 ›</text>
    </view>'''
)])

# 3) user.js 加 goWalletDetail
patch(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\user\user.js', [(
'''  goOrders() {''',
'''  // 钱包明细/充值
  goWalletDetail(e) {
    var type = (e.currentTarget.dataset && e.currentTarget.dataset.type) || 'cash';
    wx.navigateTo({ url: '/pages/wallet-detail/wallet-detail?type=' + type });
  },

  goOrders() {'''
)])

print('ALL_DONE')
