# -*- coding: utf-8 -*-
p = r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\user\user.wxss'
with open(p, encoding='utf-8') as f:
    c = f.read()
old = """.bottom-space {
  height: 40rpx;
}"""
new = """.bottom-space {
  height: 240rpx;
}"""
if old in c:
    c = c.replace(old, new, 1)
    with open(p, 'w', encoding='utf-8', newline='') as f:
        f.write(c)
    print('PATCHED_BOTTOM_SPACE')
else:
    print('NOT_FOUND')
