# -*- coding: utf-8 -*-
import io

p = r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\pages\detail\detail.js'
c = io.open(p, encoding='utf-8').read()
nl = '\r\n' if '\r\n' in c else '\n'
n = 0

# 1) 主路径 loadProduct 价格
old1 = "price: p.price ? fen2yuan(p.price) : (p.retailPrice ? fen2yuan(p.retailPrice) : '0'),"
new1 = "price: p.price ? fen2yuan(p.price) : (p.retailPrice ? yuanStr(p.retailPrice) : '0'),"
if old1 in c: c = c.replace(old1, new1); n += 1

old2 = "originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? fen2yuan(p.marketPrice) : null),"
new2 = "originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? yuanStr(p.marketPrice) : null),"
if old2 in c: c = c.replace(old2, new2); n += 1

# 2) 备用路径 loadProductFromList 价格
old3 = "price: p.price ? fen2yuan(p.price) : (p.retailPrice ? fen2yuan(p.retailPrice) : (p.salePrice ? fen2yuan(p.salePrice) : '0')),"
new3 = "price: p.price ? fen2yuan(p.price) : (p.retailPrice ? yuanStr(p.retailPrice) : (p.salePrice ? fen2yuan(p.salePrice) : '0')),"
if old3 in c: c = c.replace(old3, new3); n += 1

old4 = "originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? fen2yuan(p.marketPrice) : (p.originalPrice ? Number(p.originalPrice).toFixed(0) : null)),"
new4 = "originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? yuanStr(p.marketPrice) : (p.originalPrice ? yuanStr(p.originalPrice) : null)),"
if old4 in c: c = c.replace(old4, new4); n += 1

# 3) 新增 yuanStr 辅助函数（放在 fen2yuan 定义前）
old5 = nl.join(["// 分转元（去尾零）：100 -> \"1\"，12800 -> \"128\""])
new5 = nl.join(["// 元展示（后端已为元，如 398.00 -> \"398\"）：不做除100",
                "function yuanStr(n) {",
                "  if (!n && n !== 0) return '';",
                "  var v = Number(n);",
                "  if (isNaN(v)) return '';",
                "  return v.toFixed(2).replace(/\\.?0+$/, '');",
                "}",
                "",
                "// 分转元（去尾零）：100 -> \"1\"，12800 -> \"128\""])
if old5 in c: c = c.replace(old5, new5, 1); n += 1

io.open(p, 'w', encoding='utf-8', newline='').write(c)
print('replaced=%d' % n)
