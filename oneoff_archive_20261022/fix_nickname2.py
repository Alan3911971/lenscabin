# -*- coding: utf-8 -*-
p = r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\login\login.js'
with open(p, encoding='utf-8') as f:
    c = f.read()
old = "data: { code: loginRes.code, storeId: app.globalData.storeId || 1 },"
new = "data: { code: loginRes.code, storeId: app.globalData.storeId || 1, nickName: that.data.nickName || '' },"
if old in c:
    c = c.replace(old, new, 1)
    with open(p, 'w', encoding='utf-8', newline='') as f:
        f.write(c)
    print('PATCHED_NICKNAME')
else:
    print('NOT_FOUND')
