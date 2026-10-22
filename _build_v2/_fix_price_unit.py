# -*- coding: utf-8 -*-
"""
修 product.html 加购价格错 100 倍（既有 P0）
根因：product.html 内联定义的 window.addToCart 被后加载的 lenscabin-common.js(818行) 覆盖；
实际生效的是 common.js 版本，它按「分」处理（price>=1 就 /100）。
而 product.html 三处调用传的是「元」（288），于是被再除一次 → 2.88。
修法：三处调用改为传「分」（pr*100），并给失效的内联定义加注释防止后人再改错。
"""
import io, shutil, sys, time

TS = time.strftime('%Y%m%d-%H%M%S')
P = '/www/wwwroot/lenscabin.com/product.html'

subs = [
    # 1) 搭配推荐加购（pr 是元 → 传分）；注意源码里是 image:\' 转义写法
    (r"price:'+pr+',image:\'",
     r"price:'+Math.round(Number(pr)*100)+',image:\'", 1),

    # 2) detailAddToCart + buyNow（两处，pr 是元 → 传分）
    ("addToCart({id:parseInt(productId),name:nm,price:pr,image:img,qty:qty,color:pickedColor()});",
     "addToCart({id:parseInt(productId),name:nm,price:Math.round(Number(pr)*100),image:img,qty:qty,color:pickedColor()});", 2),

    # 3) 失效的内联定义加注释
    ("  window.addToCart=function(item){",
     "  // ★ 2026-10-22 注意：本定义在 818 行 lenscabin-common.js 之后会被【覆盖】，\n"
     "  //   实际生效的是 common.js 的版本，它按「分」处理（price>=1 就 /100）。\n"
     "  //   因此本页三处调用（detailAddToCart / buyNow / renderBought）必须传「分」。\n"
     "  //   早年这里传「元」导致加购价格变成 1/100（￥288 → ￥2.88）。\n"
     "  window.addToCart=function(item){", 1),
]

with io.open(P, 'r', encoding='utf-8', errors='replace') as f:
    src = f.read()

for i, (old, new, exp) in enumerate(subs):
    cnt = src.count(old)
    if cnt != exp:
        print('ABORT #%d expect=%d actual=%d' % (i, exp, cnt))
        sys.exit(1)
print('PRECHECK OK (%d 处)' % len(subs))

shutil.copy2(P, P + '.bak-price-' + TS)
for old, new, exp in subs:
    src = src.replace(old, new)
with io.open(P, 'w', encoding='utf-8', newline='') as f:
    f.write(src)
print('APPLIED, backup=product.html.bak-price-%s' % TS)
