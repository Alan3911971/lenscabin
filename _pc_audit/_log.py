# -*- coding: utf-8 -*-
TS = """

---

## 2026-10-22 12:20 PC 官网（lenscabin.com）全站 JS 瘫痪排查与修复

### 起因
会话原以为只有 `after-sale.html` 一处文案乱码。做了全站扫描后发现：**19 个页面里 7 个有 JS 运行时错误**，且用户可见功能真实失效。

### 四个独立故障（均已修复上线）

| # | 文件 | 故障 | 用户可见损害 |
|---|---|---|---|
| 1 | `brand-story.html` / `new-launch.html` | 某次批量插入 `<link rel="stylesheet" href="/css/mobile.css">` 时**全局替换每一个 `</style>`**；这两页的 `op()` 函数把 `</style>` 写在 `srcdoc` 的**单引号字符串**里，插入带换行 → 字符串跨行 → SyntaxError | **整个 script 块不执行**，购物车角标恒 `0`（index 正常显示数量）、预览功能失效 |
| 2 | `addresses.html` | `(a.is_default ? " default\\" : "\\")` 被啃成丢失闭合引号 | 收货地址列表永远显示静态空占位，"新增/编辑/删除/设默认"全部 `undefined` |
| 3 | `/js/cart-sync.js:108` | `btn.innerHTML = "<svg width="18" ...>` 双引号字符串内嵌未转义双引号（**7月2日遗留**，调用它的 `addresses` / `profile` 两页根本没有商品卡片） | 整个共享文件不执行，这两页购物车云同步失效 |
| 4 | `login.html:231` / `discover.html:147` / `member.html:305` | 顶层调用 `updateCartBadge()`，但 `<script src="/js/lenscabin-common.js">` 在其**之后** | 每次加载报 `updateCartBadge is not defined` |

### five、最关键的排障教训

**① 「6 个页面报错」实际只有 3 个真源 —— 别被登录跳转骗了**
`orders` / `member` / `profile` / `fission-member` 未登录时会 **302 跳 `/login.html`**，
Playwright 抓到的 pageerror 归属的是**跳转后的 login**，不是原页面。
必须同时记录 `pg.url` 才知道错误真正属于谁。→ 真源只有 login / discover / member 三处。

**② `updateCartBadge` 不是所有页面都坏 —— 同名函数覆盖要甄别**
`index` / `product` / `products` / `orders` **自己定义了** `function updateCartBadge`，
函数声明提升所以顶层调用不报错。**只有自己没定义的** login / discover / member 会挂。
别看到 `grep updateCartBadge` 有命中就改——先确认该页有没有自己的定义。
`common.js:77-79` 本身已在 `load` 时自动调用，所以那三行显式调用是**多余**的，删除即可。

**③ 缓存会让「已修复」假性复现，要用全新 context 复测**
第一次干净 context 测 member 仍报错 → 一度以为是缓存，复查才挖出 member 自己 L305 也有同样调用。
结论：**同一次 run 里复用 context 会产生缓存误导，验证必须 `browser.new_context()` 全新实例**。

**④ 改 HTML 必须用二进制 bytes，不能用 Python 文本模式**
原文件是 **CRLF**（Windows 行尾）。Python 文本读 Miranda 会 universal-newline 转成 LF，
改完 diff 变成「全文重写」，行尾悄悄全变。→ `open(..,'rb')` + `split(b'\\r\\n')` + `bytes.replace`。
同时 ssh 上传用 `cat > file` 传 stdin bytes，不要用 scp（该机 SFTP 不可用）。

**⑤ `node --check` 只能抓语法，抓不到运行时**
本次 6 处运行时错误（`updateCartBadge is not defined`）**全部逃过**静态检查，只有浏览器实测能抓。
两条都要跑：`node --check` 内联块 + Playwright 抓 `pageerror`。

**⑥ 修复字符串拼接类 bug 后，必须用 mock 数据验证生成的 HTML**
第一版给 addresses 补成了 `" default\\"" : "\\""`，功能看着正常（class 显示 `addr-card default`），
但生成的 DOM 是 `<div class="addr-card default" ="">` —— **多一个空属性**。
正确推导：`"addr-card"` + 三元 + `"><div...`，要得到 `addr-card default">`，
三元应输出 **` default`（不带引号）**，即 `(a.is_default ? " default" : "")`。
用 `page.route()` mock `/api/v1/public/addresses?phone=*` 后才看清真实的 innerHTML。

**⑦ 空占位 DIV 会伪装成「功能正常」**
`addresses` 的 `#addrList`、`after-sale` 的 `#listContainer` **静态 HTML 里就写了空态占位**
（「暂无收货地址」「加载中...」）。JS 崩了以后页面照样显示内容，看起来"没问题"，
实际 List 永远是空、按钮永远 undefined。**不能只看有没有渲染，要断言数据是活的**。

### `after-sale.html` 是三重残废（已重写）
1. 文案全部乱码（`<titleD宝后中心`、`< 返回训单表表`、`等征耈踬`、`已宮成`、`已抂绝`）
2. JS 语法崩（`{pending:待审核,...}` 引号被啃、`?関憵：` 中文冒号）
3. **后端 `/api/v1/refund` 全仓库不存在**（退款只在 merchant/admin 的 `StoreRefund`，门店维度）
   —— 所以即使 JS 修好也没有数据
4. 全站 **零个页面**链接到它（孤儿页，无入口）

处置：保留原 CSS 逐字不变（1841 字节校验一致），重写主体 + JS。
接口不可用时降级为售后引导（联系门店客服 / 查看订单），未来 API 上线即自动工作。

### 最终验证（生产真实域名，`node --check` + Playwright 双跑）
```
19/19 页内联 JS 语法 OK
19/19 页 Playwright pageerror = none（此前 7 页报错）
购物车角标：index/products/product 显示 5（mock 2+3），与预期一致
brand-story / new-launch 角标由 0 → 5
addresses：mock 两条地址 → class="addr-card default" / "addr-card" 均正确，无多余属性
after-sale：未登录→「请先登录」；已登录→售后引导；5 个 Tab 切换无报错
```

### 备份（均可秒回滚，改 HTML 即上线、无需编译）
```
/www/wwwroot/lenscabin.com/addresses.html.bak-20261022-115237
/www/wwwroot/lenscabin.com/after-sale.html.bak-20261022-115237
/www/wwwroot/lenscabin.com/brand-story.html.bak-20261022-115237
/www/wwwroot/lenscabin.com/new-launch.html.bak-20261022-115237
/www/wwwroot/lenscabin.com/login.html.bak-20261022-115237
/www/wwwroot/lenscabin.com/discover.html.bak-20261022-115237
/www/wwwroot/lenscabin.com/member.html.bak-20261022-115237
/www/wwwroot/lenscabin.com/js/cart-sync.js.bak-20261022-115237
```
"""
open('踩坑日志.md','a',encoding='utf-8').write(TS)
print('踩坑日志.md 已追加', len(TS), '字符')
