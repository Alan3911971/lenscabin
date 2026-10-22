# -*- coding: utf-8 -*-
MEM = """

---

## 2026-10-22 12:20 PC 官网（lenscabin.com）前端现状 + 全站 JS 修复

### ★ PC 站资产清单（nginx 直出静态站，改 HTML 即上线，无需编译）
- **19 个页面**（根目录 `/www/wwwroot/lenscabin.com/`）：
  `index` `products` `product` `cart` `checkout` `orders` `order` `member` `login`
  `addresses` `profile` `after-sale` `tryon` `brand-story` `discover` `new-launch`
  `fission` `fission-member` `shop`
- **共享脚本 `/js/`**：`cart-sync.js`(7月2日，陈旧) `customer-service.js` `lenscabin-common.js` `face-api.min.js`
- **`/css/mobile.css`**（2951B，真实存在）为后加的移动端适配，18/19 页 head 内引入

### ★★ 长期有效的事实
1. **`after-sale.html` 没有可用数据源**：前端调 `/api/v1/refund/list`，
   但**全仓库没有任何 Java 类注册该 mapping**（退款只存在于 merchant/admin 模块的 `StoreRefund`，门店维度）。
   且**全站零个页面链接到它**（孤儿页、无入口）。当前已重写为「不崩 + 售后引导」，
   **不要假设它能读到真实售后数据**。
2. **`/api/v1/public/products` 不支持 shape/material/search 筛选**（前端 shop.html 是本地过滤），
   `/api/v1/public/products/{id}` 详情页接口是 2026-10-22 新增的。
3. **`updateCartBadge` 的来源要分清楚**：全局定义在 `/js/lenscabin-common.js:39`（更新 `#cartBadge`，
   且该文件 load 时自动调用一次）；但 `index` / `product` / `products` / `orders` **各自又定义了一次同名函数**
   （更新各自的徽标）。改这块前务必先确认目标页有没有自己的定义，否则会误删正常代码。
4. 未登录时 `orders` / `member` / `profile` / `fission-member` 会跳 `/login.html`（带 `?redirect=`）。
   **排查 pageerror 时必须同时记录最终 URL**，否则会把 login 的错算到原页面头上。

### ★★ 两类历史批量操作留下的暗伤（已修，但同类 git introduce 要警惕）
- **A. `/css/mobile.css` 插入脚本**：按「每一个 `</style>`」全局插入并带换行。
   把 `</style>` 写在 JS 字符串里的页面（`brand-story` / `new-launch` 的 `op()` srcdoc）会被劈成跨行 → SyntaxError。
   **教训：永远不要在批量替换里把 `</style>` / `</script>` 当普通文本处理。**
- **B. 引号啃噬**：多个文件出现「字符串闭合引号丢失 / 未转义」，来源未明（疑似早期脚本）。
   分布：`addresses.html` 一处、`/js/cart-sync.js:108` 一处、`after-sale.html` 整页。
   **这类问题静态 `node --check` 能抓；但「函数未定义」类运行时错误抓不到。**

### 排障工具沉淀（可复用）
```
_pc_audit/_fix2.py   二进制方式改 HTML（保留 CRLF/BOM，避免全文 diff）
_pc_audit/_final2.py 全站 19 页 Playwright 复验（记录 pageerror + 最终 URL + 角标）
_pc_audit/_clean.py  全新 context 逐个复测（排除缓存假象）
_pc_audit/_mock_addr2.py  用 page.route() mock 接口，验证生成的 innerHTML 是否干净
```
**两条都必须跑**：`node --check` 抓语法 + Playwright 抓运行时。只跑前者会漏掉本次全部 6 处运行时错误。

### 本次上线（全部谨慎已校验，未编译，改 HTML 即生效）
`brand-story` `new-launch` `addresses` `after-sale`（重写）`login` `discover` `member` `/js/cart-sync.js`
统一备份后缀 `.bak-20261022-115237`，还有一个 `js/cart-sync.js.bak-20261022-115237`，均可秒回滚。
**结果：19/19 页 `node --check` OK、19/19 页 pageerror = none（修复前 7 页报错）。**
"""
open('共享记忆.md','a',encoding='utf-8').write(MEM)
print('共享记忆.md 已追加', len(MEM), '字符')

import os
d='.workbuddy/memory'
os.makedirs(d, exist_ok=True)
WD = """

## 12:20 PC 官网全站 JS 瘫痪修复（续本日 10:50 shop.html 修复）

原本以为只有 `after-sale.html` 文案乱码，全站扫描后发现**19 页中 7 页有 JS 运行时错误**，均为真实用户功能失效。

修了 7 个文件（均在 `/www/wwwroot/lenscabin.com/`，备份后缀 `.bak-20261022-115237`）：
1. `brand-story.html` / `new-launch.html` —— mobile.css 批量插入把 `op()` 的 srcdoc 字符串劈成跨行，
   整个 script 块不执行 → **购物车角标恒 0**（修复后正常显示 5）
2. `addresses.html` —— 三元表达式丢了两个闭合引号 → 地址列表永远空、按钮全 undefined
3. `/js/cart-sync.js:108` —— 双引号串内嵌未转义双引号，整个共享文件不执行
4. `login.html` / `discover.html` / `member.html` —— 顶层调用 `updateCartBadge()` 但 common.js 在其后加载
5. `after-sale.html` —— 重写（原页文案乱码 + JS 崩 + **后端 `/api/v1/refund` 根本不存在** + 无入口）

验证：19/19 页 `node --check` OK、19/19 页 Playwright pageerror = none。
教训已写入 `踩坑日志.md`（五条）与 `共享记忆.md`（PC 站资产清单 + 长期事实）。

待用户决策的遗留项：
- `products.html` 与 `shop.html` 功能重复，是否合并
- 18 页统一设计预览已确认但**尚未落到生产**（生产仍是旧版含 5 套杂色）
- `tryon_fix_base.html` / `tryon_new.html` 两个 7 月临时文件仍在根目录、公网可直接访问
"""
open(os.path.join(d,'2026-10-22.md'),'a',encoding='utf-8').write(WD)
print('工作日志已追加', len(WD), '字符')
