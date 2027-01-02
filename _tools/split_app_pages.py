# -*- coding: utf-8 -*-
"""把 _app_full_preview.html 的 64 屏拆成 7 个物理页 + 共享 screens.js + app-split.css。

真源：_app_v2/_nav_map.json（屏 -> 物理页归属，由 gen_nav_map.py 生成并 64/64 对账）。
输出：_app_v2/split/（构建产物目录，后续合入 storeapp 时再迁，不直接覆盖生产镜像页）。

规则：
  - login 页 nav_map 无屏，从 _app_v2/split-src/login.html 移植生产版（增量改造，不重写）。
  - c tab 的 4 屏每屏一页（cact/cgroup/corder/cpaid.html，C 端承接不带底栏与状态栏、不加载 app-core）。
  - 其余 5 页（home/goods/ai/orders/biz）带状态栏 + 底栏，页内 show() 显隐 + #s-xxx 深链，
    加载 app-core.js（生产版公共 JS 全量复制在 split-src/）+ 各页接线脚本 page-<key>.js。
  - ⛔ 2026-11-24 起本脚本默认禁止重跑（fail-closed 闸门见 guard_before_build）：
    真源已迁至 _app_v2/_live/，split/ 与 split-src/ 是 11-09 的旧构建产物。
    重跑会 rmtree(OUT) 冲掉全部手工补丁、把 ASSET_V 打回旧戳并注入 split-src 未跟踪 WIP。
    需要重建时必须先把 _live 独有补丁回迁 split-src、同步 ASSET_V、清理 WIP，
    三项预检全过后再显式设置 LC_ALLOW_SPLIT_REBUILD=1；日常双份同步靠定向 cp。
  - 每页默认屏 = 底栏主屏（ai 页默认 aipick）；默认屏带 class "on"。
  - 跨页跳转优先走 AppGo（自动加 ?v= 时间戳，避开 WebView 缓存停在旧版的坑）；无 AppGo 时退回 location.href。
  - 预览稿的演示脚本（8600 行）不带过来：骨架只做导航壳，屏内交互随"逐屏接真数据"迁移。

用法：python _tools/split_app_pages.py   （默认拒绝；仅在三项预检通过后允许 LC_ALLOW_SPLIT_REBUILD=1）
"""
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PREVIEW = ROOT / "_app_full_preview.html"
NAV = ROOT / "_app_v2" / "_nav_map.json"
SRC = ROOT / "_app_v2" / "split-src"
OUT = ROOT / "_app_v2" / "split"
LIVE = ROOT / "_app_v2" / "_live"
LIVE_JS = ROOT / "_app_v2" / "_live_js"

# 静态资源版本号（规矩 123：改了公共 JS/CSS 必须升 ?v=，否则 WebView 与浏览器
# 会继续用缓存里的旧文件——本项目 app.js 的 ?v= 曾写死在 12 个页面里，踩过两次）。
ASSET_V = "20261109i"

MAIN_SCREEN = {"home": "home", "goods": "goods", "ai": "aipick",
               "orders": "orders", "biz": "biz"}  # 页 -> 默认屏TABBAR_GO = {"ai": "aipick"}  # tab key -> 底栏按钮 data-go（其余同名）
EXTRA_ATTRS = ["data-seg", "data-ertab", "data-mktt", "data-zt",
               "data-sft", "data-syt", "data-bnat", "data-tab",
               # 会员上下文：从会员列表/详情点「开单」要把 mid/姓名带到开单屏，
               # 否则开单页只有空壳，店员得重新搜人（等于白点一次）
               "data-mid", "data-cust",
               # AI 屏：选 Agent 页输入的那句话要带进会话直接发（page-ai.js 用隐藏
               # data-go="chat" 按钮走本壳的点击委托，避免自己改 hash 不激活屏）
               "data-msg",
               # 顾客下钻：cid=手机号原文（无手机号的单是 NOPHONE 桶），
               # kind=ORDER|REFUND + rid=订单/退款主键。走壳的 activate 而不是
               # 屏内自己切 class —— 这样才能被 history 记住、也能深链
               # （#s-recdetail&kind=ORDER&rid=12）
               "data-cid", "data-kind", "data-rid",
               # 第 2 批最后 3 屏：单据类型深链。s-erpnew 顶栏「改用文本解析」会在运行时
               # 把当前页签写到 data-doc（in/out/pd），壳把它塞进 __screenParams.doc，
               # s-aierp 的 screen:enter 读同一个键落到对应 docType。
               "data-doc"]


def extract_parts(html):
    css = re.search(r"<style>(.*?)</style>", html, re.S).group(1)
    starts = [(m.start(), m.group(1), m.group(2))
              for m in re.finditer(r'<div class="screen([^"]*)" id="s-([\w-]+)"', html)]
    if len(starts) != 64:
        sys.exit(f"FATAL: 屏数 {len(starts)} != 64，预览稿结构变了，先修脚本")
    tb = html.find('<div class="tabbar" id="tabbar">')
    tb_end = html.index("</div>", tb) + len("</div>")
    tabbar = html[tb:tb_end]
    di = html.find('<div class="device-inner">')
    prefix = html[di:starts[0][0]]  # device-inner 开标签 + notch + statusbar

    bounds = [s[0] for s in starts] + [tb]
    blocks = {}
    for i, (pos, cls, sid) in enumerate(starts):
        blk = html[bounds[i]:bounds[i + 1]]
        # 去掉块尾夹的注释与空白（属于下一屏的分隔注释）
        blk = re.sub(r"(?:\s*<!--[^>]*-->)+\s*$", "", blk)
        # 归一化 on：默认屏由生成侧决定
        blk = blk.replace(f'<div class="screen{cls}" id="s-{sid}"',
                          '<div class="screen" id="s-%s"' % sid, 1)
        blocks[sid] = blk.rstrip() + "\n"
    # 平衡性守恒校验（算错不报错，必须硬校验）
    for sid, blk in blocks.items():
        if len(re.findall(r"<div\b", blk)) != len(re.findall(r"</div>", blk)):
            sys.exit(f"FATAL: s-{sid} div 不平衡")
    return css, prefix, tabbar, blocks


# 每页的完整脚本清单（按序注入；不在表里的页默认就一个 page-<key>.js）
# 表里列了就必须把 page-<key>.js 自己写在首位，否则该页接线脚本不会被挂载
EXTRA_SCRIPTS = {
    # 会员两屏 + 开单屏 + 试戴屏 + 我的屏 + 门店与员工屏：各模块独立成文件，
    # 不让工作台脚本继续膨胀
    "home.html": ["page-home.js", "page-members.js", "page-order.js", "page-tryon.js",
                  "page-me.js", "page-staff.js"],
    # 商品页 + 扫码盘点 + 进销存（2026-11-09：s-scan / s-erp 接真数据后各自单独成文件，
    # 不塞进已经 11KB 的 page-goods.js —— 三者数据源不同，合并后改一处要通读三屏）
    "goods.html": ["page-goods.js", "page-scan.js", "page-erp.js",
                   "page-erpnew.js", "page-aierp.js"],
    # biz 页默认只挂 page-biz.js（目录计数/批次横幅）；收款流水单独成文件
    # （2026-11-09 s-paylist 接真数据，金额口径独立，不与目录逻辑混在一个文件）
    # page-cust.js：顾客消费明细 + 消费凭证（2026-11-09 第 2 批第 10/11 屏）。
    # 单开文件不塞 page-fin.js —— 那三个 IIFE 已经是「钱」的视角（收款/对账/营收），
    # 这两屏是「人」的视角（按手机号归因），聚合键不同，混在一起改一处要通读两套口径。
    # page-discount.js：折扣屏（多副折扣只读 + 首单折扣可改）。单开文件不塞 page-biz.js ——
    # 那文件管目录/批次/待办，再加一个带表单与 PUT 的屏会彻底读不动。
    # page-bizhome.js：经营首页（s-biz，biz 页默认屏）。四个已上线接口聚合 + 店长权限降级，
    # 与 page-biz.js 的「目录/批次」职责完全不同，单开。
    # page-cash.js：提现审核（s-cash，第 2 批第 14 屏）。四个后端接口 2026-10-18 就齐了，
    # 但前端一直没接 ⇒ 目录那颗「2 笔待审」和整屏都是预览稿。★ 这是**真打款**屏：
    # 进屏无条件重拉、不按 role 预判写权限、结果只用服务端 message 原文、驳回原因必填。
    # 与前面几个「钱」的屏（收款/对账/营收）不同源，单开不塞 page-fin.js。
    "biz.html": ["page-biz.js", "page-fin.js", "page-bizana.js", "page-cust.js",
                 "page-discount.js", "page-bizhome.js", "page-cash.js",
                 "page-pricezone.js"],
    # AI 开单要出付款码：qrcode.min.js 用仓库里的本地副本（mod-admin 那份），
    # 不引 CDN —— 门店断外网时 CDN 拉不到，付款码就白屏了
    "ai.html": ["qrcode.min.js", "page-ai.js"],
}

# ---------------------------------------------------------------------------
# 屏内结构补丁（生成期替换预览稿的演示件 → 真实容器）
#
# 为什么在生成期改而不在运行时删：预览稿的试戴屏有 4 张写死顾客卡、「本次已开单」
# 假账单块、以及一句「converted 自动回写」的假说明（lc_tryon_record 根本没有 converted 列）。
# 运行时删节点要按文本找兄弟节点，脆弱且留下死 DOM；在生成期换成空容器，
# page-tryon.js 只管 innerHTML 填充，DOM 里不会残留演示数据。
#
# 每个 patch = (正则, 替换, count)；正则按 re.S 跨行匹配。
# ---------------------------------------------------------------------------
SCREEN_PATCHES = {
    "tryon": [
        # ① 顶部统计三格 → 真实字段容器（次数不是「人数」，接口按记录算）
        (r'<div class="tkbar">\s*<div class="big">9<small>人</small></div>\s*'
         r'<div class="tx"><b>今天试了没买</b><span>今日 27 次试戴 · 已开单 3 人</span></div>\s*</div>',
         '<div class="tkbar">\n'
         '                <div class="big" id="tyToday">—<small>次</small></div>\n'
         '                <div class="tx"><b>今日试戴</b><span id="tySub">近 7 日 — 次 · 未归属 — 条</span></div>\n'
         '              </div>', 1),
        # ② 待跟进分组头 → 真实计数（「按停留时长」排序无接口，改为静态说明）
        (r'<div class="grp"><b>待跟进</b><em>9</em><a href="#" data-act="tryon-sort">按停留时长 ›</a></div>',
         '<div class="grp"><b>待跟进</b><em id="tyUnN">—</em>'
         '<span class="tyord">按试戴时间倒序</span></div>', 1),
        # ③ 4 张演示卡 + 「本次已开单」假块 → 真实列表容器（保留后面的拍照弹层）
        (r'<div class="tcard">.*?(?=<div class="tryon-ov")', '<div id="tyList"></div>\n\n              ', 1),
        # ④ 「converted 自动回写」假说明 → 真实口径说明容器
        (r'<div style="font-size:11px; color:var\(--sub-2\); line-height:1\.6; margin:14px 2px 4px">.*?'
         r'面部数据不上手机屏。\s*</div>', '<div id="tyNote"></div>', 1),
        # ⑤ 弹层「去开单」原来挂 data-agent="ORDER"（预览稿的假 AI 入口），
        #    改由 page-tryon.js 动态设 data-go="order" + data-mid
        (r'<button class="btn" data-agent="ORDER" id="shotOrder">去开单</button>',
         '<button class="btn" id="shotOrder">去开单</button>', 1),
    ],
    # -----------------------------------------------------------------------
    # 我的（s-me）：预览稿整屏是写死的「张店长 / 南京西路店 / 12 员工 / 营业中·
    # 3 台设备在线 / 余额 1.2 万 token」。这些字段 App 端一个都没有：
    #   · /my 无 storeName（只有 storeId）→ 店名不显示
    #   · 无门店切换、无设备、无 token 余额接口（都只在 PC 后台）
    #   · 员工数可用 /staff（本店全量、无分页）
    # 所以把「门店」「系统」两段整体换成「我的业绩」「我的权限」两个真实容器，
    # 并把真实业绩/权限交给 page-me.js 渲染。
    # -----------------------------------------------------------------------
    "me": [
        # ① 身份卡：写死店长姓名/角色/店名/员工数 → 真实字段
        #    ★ 别用 <span class="lv"> 做角色标签：.lv 在其它屏是进度条（left/right/height/box-shadow）
        (r'<div class="member-head" style="background:var\(--ink\)">\s*'
         r'<div class="nm">张店长 <span class="lv">MANAGER</span></div>\s*'
         r'<div class="mt"><span><b>南京西路店</b>当前门店</span><span><b>12</b>员工</span></div>\s*</div>',
         '<div class="member-head" style="background:var(--ink)">\n'
         '                <div class="nm"><span id="meName">—</span>'
         '<span class="merole" id="meRole">—</span></div>\n'
         '                <div class="mt" id="meMeta"></div>\n'
         '              </div>', 1),
        # ② 「门店」4 个入口 + 「系统」4 个入口 → 业绩 + 权限（都无 App 接口）
        (r'<div class="grp" style="margin-top:16px"><b>门店</b><em>可切换</em></div>.*?'
         r'(?=<div class="grp"><b>其他</b></div>)',
         '<div class="grp" style="margin-top:16px"><b>我的业绩</b><em id="mePerfTag">—</em></div>\n'
         '              <div id="mePerf"></div>\n\n'
         '              <div class="grp"><b>我的权限</b><em id="mePermTag">—</em></div>\n'
         '              <div id="mePerm"></div>\n\n              ', 1),
        # ③ topbar 的「设置」没有对应屏（预览稿里也没实现）→ 改显示在册员工数
        (r'<span class="act" data-act="me-set">设置</span>',
         '<span class="act" id="meTop"></span>', 1),
        # ④ 退出登录之后补口径说明容器（哪些数没上屏、为什么）
        (r'(<button class="entry" data-act="logout">.*?</button>)',
         r'\1\n              <div id="meNote" class="menote"></div>', 1),
        # ⑤ 「全部功能 9 组 64 项，可搜」：64 是错的（实际 63 条），且这类计数写死必然过期
        #    → 改成描述，条数由 s-all 进屏时自己算
        (r'<b>全部功能</b><small>9 组 \d+ 项，可搜</small>',
         '<b>全部功能</b><small>按分组浏览，可搜</small>', 1),
    ],
    # -----------------------------------------------------------------------
    # 商品（s-goods）：预览稿整屏是写死的「486 在售 SKU / 7 低于安全库存 /
    # 3 本月待盘 / 3 条库存预警 / 4 个进销存键 / 3 条最近商品」。
    # 接口只有一个：GET /products?keyword=&size=（无分页、无排序）。
    #   · 在售 SKU 可算（返回条数）；「低于安全库存」算不出 —— 接口只回 stock，
    #     没回 safetyStock（表里有）；「本月待盘」App 端无盘点接口。
    #   · 配镜套餐 / 品牌 / 分类三个 tab 无 App 接口 → 删。
    #   · 进销存四屏（erp/scan）属第 2 批，点进去是空 #sfPane 类空壳 → 删。
    #   · 「最近商品」无意义：接口 findByStatus 没有 ORDER BY，"最近"是编的 → 删。
    # -----------------------------------------------------------------------
    "goods": [
        # ① 4 个 tab（商品/配镜套餐/品牌/分类）→ 只有「商品」有接口
        (r'<div class="segbar" id="gdTab">.*?</div>\s*(?=<div id="gdPaneMain">)', '', 1),
        # ② 3 格台账 + 库存预警 + 进销存 4 键 + 最近商品 3 条 → 真实容器
        (r'<div class="ledger" style="grid-template-columns:repeat\(3,1fr\)">.*?'
         r'(?=<div id="gdPane" hidden>)',
         '<div class="ledger" id="gdLedger" style="grid-template-columns:repeat(3,1fr)"></div>\n\n'
         '              <div class="fbar" style="margin-top:10px">\n'
         '                <input type="search" id="gdKw" placeholder="搜商品：名称 / 条码 / 货号 / 品牌" '
         'autocomplete="off">\n'
         '              </div>\n\n'
         '              <div class="grp"><b>商品</b><em id="gdCnt">—</em></div>\n'
         '              <div id="gdList"></div>\n'
         '              <div id="gdNote" class="menote"></div>\n'
         '              </div>\n              ', 1),
        # ③ topbar「新增」：quick-create 是 OPERATOR 及以上的写操作（不含导购）+ 必须拍照，
        #    本轮不做 → 改为显示商品条数
        (r'<span class="act" id="gdAdd" data-act="goods-add">新增</span>',
         '<span class="act" id="gdTop"></span>', 1),
    ],
    # -----------------------------------------------------------------------
    # 门店与员工（s-staff）：预览稿是写死的「12 人 / 4 个角色 / 3 台设备 /
    # 运维授权口令 + 验证留痕」。真接口只有一个：GET /merchant/api/app/staff
    # （本店全量、无分页、只读、不返回 must_change_password）。
    #   · 员工：真数据（姓名 / 手机 / 登录名 / 角色 / 状态 / 导购档案绑定）
    #   · 角色：由同一份名单汇总人数 —— 角色是真、人数是真，**权限细则没有 App 接口**，
    #     所以 tab 名从「角色权限」改成「角色」，不列权限项（列出来只能是抄设计稿）。
    #   · 设备：lc_tryon_device 有真数据，但接口只在总后台 TryonDeviceController ——
    #     门店 App 无接口 ⇒ 不留 tab，只在下面对照说明里写清去哪看。
    #   · 运维授权：设计稿引用的 lc_store_op_auth 表在生产不存在（SHOW TABLES 为空），
    #     整块能力未落地 ⇒ 不留 tab。留一个点进去是空的入口，比没有更糟（同商品屏删 4 键）。
    # -----------------------------------------------------------------------
    "staff": [
        # ① 「角色权限」→「角色」：本页只汇总人数，没有权限项可列
        (r'<button data-sft="role">角色权限</button>',
         '<button data-sft="role">角色</button>', 1),
        # ② 删「设备」「运维授权」两个无接口的 tab
        (r'\s*<button data-sft="device">设备</button>\s*<button data-sft="opauth">运维授权</button>',
         '', 1),
        # ③ 搜索框：接口没有 keyword 参数，前端过滤（静态 DOM，不随渲染重建，输入不丢焦点）
        (r'(<div class="segbar" id="sfTab">\s*<button class="on" data-sft="staff">员工</button>'
         r'\s*<button data-sft="role">角色</button>\s*</div>)',
         r'\1\n              <div class="fbar" id="sfBar" style="padding-left:0;padding-right:0">'
         r'\n                <input type="search" id="sfQ" placeholder="搜姓名 / 登录名 / 手机尾号" '
         r'autocomplete="off">\n              </div>', 1),
        # ④ 说明块：预览稿那句「设备管理 App / Web 后台都还没有接口」是错的
        #    （总后台 mod-admin 的 TryonDeviceController 就是设备管理），连同「员工管理接的是真链路」
        #    的自夸一起换成如实口径。
        (r'<div class="gap" style="margin-top:10px">\s*'
         r'<div class="hh"><b>员工与角色的后端真相</b>[\s\S]*?</p>\s*</div>',
         '<div class="gap" style="margin-top:10px">\n'
         '                <div class="hh"><b>这一屏哪些是实的</b>'
         '<span class="tag jade"><i></i>照实</span></div>\n'
         '                <p>员工名单、角色、在职/停用人数都来自 '
         '<code>GET /merchant/api/app/staff</code>（本店全量，无分页），可以当真。<br>'
         '<b>只读</b>：新增 / 停用 / 重置密码在电脑端 <code>MerchantStaffController</code>，'
         '角色权限在 <code>MerchantRoleController</code>，App 端没有这两个写接口，所以这里不放按钮。<br>'
         '<b>手机号打了码</b>：本屏对所有已登录员工可见，只显示前 3 后 4 位，'
         '要完整联系方式回电脑端看。<br>'
         '<b>设备不在这屏</b>：试戴设备（<code>lc_tryon_device</code>）由总后台登记管理，'
         '门店 App 没有设备接口 —— 原来那个「设备」tab 是设计稿的演示列表，已删。<br>'
         '<b>「运维授权」已删</b>：设计稿写的 <code>lc_store_op_auth</code> 表在库里不存在，'
         '能力没落地，不该留一个点进去是空的入口。</p>\n'
         '              </div>', 1),
    ],
    # -----------------------------------------------------------------------
    # 全部功能（s-all）：纯导航目录，本身不带数据，所以没有横幅。
    # 但目录条目的副标题里塞着预览稿写死的数字 —— 其中两条会主动误导：
    #   · 「门店与员工 12 人」：s-staff 已接真数据，生产 store 1 实际 6 人 ——
    #     写死的人数与真页对不上，等于在目录里造一个新假数。
    #   · 「设备管理 2 在线 / 1 离线」：设备 tab 已删（App 无设备接口），
    #     这个入口点进去只会落到员工 tab，属于我自己改出来的死链。
    # -----------------------------------------------------------------------
    "all": [
        (r'\s*<button class="entry" data-go="staff" data-sft="device">.*?</button>', '', 1),
        (r'<button class="entry" data-go="staff"><span class="ic">店</span>'
         r'<span class="tx"><b>门店与员工</b><small>12 人</small></span>',
         '<button class="entry" data-go="staff"><span class="ic">店</span>'
         '<span class="tx"><b>门店与员工</b></span>', 1),
        # 财务组插「收款流水」入口（2026-11-09 s-paylist 接真数据）。
        # 预览稿目录没有这屏的入口（靠对账屏 data-pm 分平台跳入，对账屏还是静态件），
        # 不加入口，接了真数据也只有深链能到，等于白接。
        (r'(<button class="entry" data-go="fin"><span class="ic">财</span>'
         r'<span class="tx"><b>财务概览</b>.*?</button>)',
         r'\1\n'
         r'              <button class="entry" data-go="paylist"><span class="ic">流</span>'
         r'<span class="tx"><b>收款流水</b><small>微信 / 支付宝 / 现金 / 刷卡</small></span>'
         r'<span class="fm fm-n">N</span><span class="chev">›</span></button>', 1),
        # 财务组再插「顾客消费明细」（2026-11-09 s-revcust/s-recdetail 接真数据）。
        # 预览稿这两屏没有目录入口，只有「营收明细点顾客名」这一条下钻路径 ——
        # 而营收明细已上线的行是流水（一笔收款/退款），下钻我也补了（见 page-fin.js
        # 的 data-go="revcust"）。两条路都留：目录适合「我要找某个人」，
        # 下钻适合「这笔钱是谁的」。消费凭证不单独给入口，它只能从某个人的流水点进去 ——
        # 单笔凭证脱离人没有意义，给了入口点进去也只会看到「没有指定凭证」。
        (r'(<button class="entry" data-go="rec"><span class="ic">对</span>)',
         r'              <button class="entry" data-go="revcust"><span class="ic">客</span>'
         r'<span class="tx"><b>顾客消费明细</b><small>按人归因 · 手机号合并账号</small></span>'
         r'<span class="fm fm-l">L</span><span class="chev">›</span></button>\n              \1', 1),
    ],
    # -----------------------------------------------------------------------
    # 进销存（s-erp）：页脚那段「进销存的后端真相」是上一版写的推断，
    # 其中「入库/出库在门店 App 后台没有接口」自 2026-11-09 起已不成立
    # （新增 GET /merchant/api/app/inventory/orders）。留着一句过时的结论，
    # 比不写更糟——它会被当成事实。这里换成空容器，由 page-erp.js 用实测口径重写。
    # -----------------------------------------------------------------------
    "erp": [
        # 锚点收在 <p>…</p> + 本块自己的 </div>：不能写成 `.*?</div>\s*</div>`，
        # 非贪婪会跨过 .gap 的闭合去吃 .scroll 的闭合，结果少一个 </div>（结构自检报 52/51）
        (r'<div class="gap" style="margin-top:10px">\s*'
         r'<div class="hh"><b>进销存的后端真相</b>.*?</p>\s*</div>',
         '<div class="gap" style="margin-top:10px" id="erNote"></div>', 1),
    ],
    # -----------------------------------------------------------------------
    # 折扣（s-discount，2026-11-09 接真数据 MerchantAppDiscountController）
    #
    # 预览稿这一屏全是演示件，接真数据后两个页签的**内容整块交给 page-discount.js 渲染**：
    # 保留 .segbar 页签条与 #dsPaneMulti/#dsPaneFirst 两个壳，只把里面的写死内容清空。
    # 为什么整块清空而不是逐处替换：里面是「规则 3 条」「2 副 9 折 / 3 副 85 折 / 4 副 8 折」
    # 「生效中 · 截止 2026-12-31」「¥1,198 → ¥1,148.10 让利 ¥49.90」这类**按真库一条都不成立**
    # 的假数据（lc_multi_discount 生产 0 行；首单折扣 2026-10-31 就过期了）。
    # 逐处替换等于给假数据打补丁，漏一处就上线一处。
    #
    # 另外砍掉顶栏「＋ 新建」：多副折扣不给写（结算不读这张表，配了不打折），
    # 首单折扣的写入口在下方表单里（那里有开关与保存），不需要顶栏再放一个「新建」。
    "discount": [
        (r'(<h1>折扣</h1>)<button class="act" data-mknew="MULTI">＋ 新建</button>', r'\1', 1),
        # 多副折扣页签内容 → 空容器
        (r'<div id="dsPaneMulti">.*?(<div id="dsPaneFirst")',
         '<div id="dsPaneMulti"><div id="dsMulti"></div></div>\n              \\1', 1),
        # 首单折扣页签内容 → 空容器（屏尾三级闭合的缩进是这屏唯一的，见下方固定串）
        (r'<div id="dsPaneFirst" style="display:none">[\s\S]*?\n              </div>\n            </div>\n          </div>\n',
         '<div id="dsPaneFirst" style="display:none"><div id="dsFirst"></div>\n'
         '              </div>\n            </div>\n          </div>\n', 1),
    ],
    # -----------------------------------------------------------------------
    # 顾客消费明细（s-revcust，2026-11-09 接真数据 MerchantAppCustomerController）
    #
    # 这屏在预览稿里是「单顾客的明细」（revCust 变量由点顾客名设值），没有列表态。
    # 真实现给了两种态共用一个屏：目录点进来是「本店顾客列表」，带 cid 是单人明细。
    # 三处生成期改造：
    #   · 「导出」按钮砍掉 —— App 没有导出接口，点了没反应比没有更糟
    #   · 「支付方式」分组与容器加 id，列表态要整块隐藏（单人的支付方式分布
    #     对着一群人没有意义）；「消费明细」标题加 id，列表态改叫「顾客」
    #   · 顶部加 #rcCrumb，明细态放「‹ 全部顾客」返回（壳的 history.back 会退出整屏）
    # 页脚口径整段换掉：预览稿写「按 customerId 归因、储值走 RC 台账」，
    # lc_member_wallet 生产 0 行、订单字段叫 member_id，两句都不成立。
    "revcust": [
        (r'(<h1>顾客消费明细</h1>)<span class="act" data-act="rev-export">导出</span>',
         r'\1', 1),
        (r'<div class="scroll">\s*<div id="rcHead"></div>',
         '<div class="scroll">\n              <div id="rcCrumb"></div>\n              <div id="rcHead"></div>', 1),
        (r'<div class="grp"><b>支付方式</b><em>按实付笔数</em></div>',
         '<div class="grp" id="rcPayGrp"><b>支付方式</b><em id="rcPayEm">按笔数</em></div>', 1),
        (r'<div class="grp"><b>消费明细</b><em id="rcN"></em></div>',
         '<div class="grp"><b id="rcListT">消费明细</b><em id="rcN"></em></div>', 1),
        (r'<div class="gap"><div class="hh"><b>口径</b><span class="tag ghost"><i></i>按人归因</span></div>'
         r'\s*<p>同一顾客的.*?</p></div>',
         '<div class="gap" id="rcNote"></div>', 1),
    ],
    # -----------------------------------------------------------------------
    # 消费凭证（s-recdetail，2026-11-09 接真数据 /customers/receipt）
    # 只砍「导出」；#rdHead / #rdBody / #rdActs 三个容器预览稿已经是空的，
    # 全部内容由 page-cust.js 第二个 IIFE 渲染（含「看这位顾客」唯一一个按钮）。
    "recdetail": [
        (r'(<h1>消费凭证</h1>)<span class="act" data-act="rev-export">导出</span>',
         r'\1', 1),
    ],
    # -----------------------------------------------------------------------
    # 收款流水（s-paylist，2026-11-09 接真数据 GET /merchant/api/app/payments）：
    # 预览稿这屏叫「微信收款」，按支付方式分屏、靠对账屏 data-pm 跳进来，
    # 页脚写着「按 paymentMethod 归集」—— 都与真实实现（lc_payment_record 按笔流水
    # + 状态过滤）不一致。标题、导出假按钮、页脚口径三处都在生成期换掉：
    #   · 标题「微信收款」→「收款流水」（平台在行内显示，不再分屏）
    #   · 「导出」按钮砍掉：App 没有导出接口，放着就是点了没反应的假按钮
    #   · 页脚换成 #plNote 空容器，由 page-fin.js 用实测口径重写
    "paylist": [
        (r'<h1 id="plTitle">微信收款</h1>', '<h1 id="plTitle">收款流水</h1>', 1),
        (r'<span class="act" data-act="pay-export">导出</span>', '', 1),
        (r'<div class="gap"><div class="hh"><b>这一屏只回答一件事</b>.*?</p></div>',
         '<div class="gap" id="plNote"></div>', 1),
    ],
    # -----------------------------------------------------------------------
    # 对账单（s-bills，2026-11-09 接真数据 GET /merchant/api/app/settlements）：
    # 预览稿头部「本月待结 ¥54,982.60 · 12-03 出单」是编的 —— 平台出单前门店
    # 根本不知道金额与日期，显示猜测值比对账更危险。整段（假头部 + 假分组计数 +
    # 三张假月卡）换成 #blHead / #blN / #blList 三个容器，由 page-fin.js 渲染。
    # 页脚「对账单是谁出的」口径是对的（平台出 lc_settlement、门店只读），保留。
    # 「导出」按钮砍掉：App 没有导出接口，导出回 PC。
    "bills": [
        (r'<span class="act" data-act="bill-export">导出</span>', '', 1),
        # 页脚这句是预览稿口径：本轮起「本月待结」不造数（平台出单前门店不知道金额），
        # 只显示已出的单，所以把这句一并改掉，免得页脚承诺页面上不存在的东西
        (r'App 端只给「看本月待结 \+ 看过往期」，导出回 PC。',
         'App 端只看已出的单，不造「本月待结」，导出回 PC。', 1),
        (r'<div class="block" style="background:var\(--ink\);color:var\(--paper\);border-color:var\(--ink\)">.*?'
         r'(?=<div class="gap"><div class="hh"><b>对账单是谁出的</b>)',
         '<div id="blHead"></div>\n\n              '
         '<div class="grp"><b>按月出单</b><em id="blN"></em></div>\n'
         '              <div id="blList"></div>\n\n              ', 1),
    ],
    # -----------------------------------------------------------------------
    # 财务概览（s-fin，2026-11-09 接真数据 GET /merchant/api/app/finance/overview）：
    # 预览稿四块全是编的（今日实收 ¥8,420 / 镜架42%镜片49%服务9% / 对账差异 1 笔），
    # 逐块换成容器，由 page-fin.js 第三个 IIFE 渲染。财务工具 6 个入口是导航不是数据，保留。
    #   · 「导出」假按钮砍掉（App 没有导出接口，导出回 PC）
    #   · 待处理块：预览稿是「对账差异 1 笔」—— App 端没有对账数据源，编差异比留空更糟，
    #     换成真实可查的「已发起未支付 N 笔」（lc_payment_record CREATED，全时段）
    "fin": [
        (r'<span class="act" data-act="fin-export">导出</span>', '', 1),
        # 今日实收 hero（含渠道假数字）→ #finHead
        (r'<div class="block" style="background:var\(--ink\);color:var\(--paper\);border-color:var\(--ink\)">\s*'
         r'<div[^>]*>今日实收</div>.*?(?=<div class="grp"><b>收入结构</b>)',
         '<div id="finHead"></div>\n\n              ', 1),
        # 收入结构（三条假 bar-row）→ #finMonth 计数 + #finStruct 容器
        (r'<div class="grp"><b>收入结构</b><em>本月</em></div>\s*'
         r'<div class="block">\s*(?:<div class="bar-row">.*?</div>\s*){3}</div>',
         '<div class="grp"><b>收入结构</b><em id="finMonth"></em></div>\n'
         '              <div class="block" id="finStruct"></div>', 1),
        # 待处理（假对账差异）→ #finPendN 计数 + #finPend 容器
        (r'<div class="grp"><b>待处理</b><em>1</em></div>\s*'
         r'<button class="entry" data-go="rec">.*?</button>',
         '<div class="grp"><b>待处理</b><em id="finPendN"></em></div>\n'
         '              <div id="finPend"></div>', 1),
        # 页脚口径说明（最后一个入口之后插空容器）
        (r'(<button class="entry" data-go="charge" data-zt="settle">.*?</button>)',
         r'\1\n              <div class="gap" id="finNote"></div>', 1),
        # 「提现审核 · 2 笔待审」是预览稿写死数字。s-cash 接真数据后由 page-cash.js
        # 按 /fission/withdraws 的 pendingCount 填；**源 HTML 里也必须清掉**，
        # 不能只靠运行时 textContent 覆盖（规矩 318：留着会被下一个人当真口径抄回去）。
        (r'(<small class="wdpend" data-suf=" · 会员提现">)2 笔待审(</small>)',
         r'\1—\2', 1),
    ],
    # -----------------------------------------------------------------------
    # 财务对账（s-rec，2026-11-09 接真数据 GET /merchant/api/app/finance/recon）：
    # 预览稿是「系统 vs 平台账单逐笔比差异 + 标记已核」，两样都没有数据源 ——
    # 平台账单不在库里（T+1 未接入），「标记已核」连 PC 接口都没有。
    # 真实能力是系统侧累计汇总 + 退款申请台账（lc_store_refund，店长要跟的活）：
    #   · hero / 分平台表 / 差异块全部换容器，由 page-fin.js 第四个 IIFE 渲染
    #   · 「标记已核」按钮砍掉（只读屏不留写操作的假按钮）
    #   · ckhint「点一行看哪几位客人付的」承诺了不存在的交互 → 换成真实口径说明
    "rec": [
        (r'<span class="act" data-act="rec-check">标记已核</span>', '', 1),
        # hero（今日对账·系统 vs 平台账单 + 假差异）→ #recHead
        (r'<div class="block" style="background:var\(--ink\);color:var\(--paper\);border-color:var\(--ink\)">\s*'
         r'<div[^>]*>今日对账[^<]*</div>.*?(?=<div class="grp"><b>按收款方式对</b>)',
         '<div id="recHead"></div>\n\n              ', 1),
        # 分平台表（5 行「系统 / 平台」假对照）→ 清空容器，计数 em 换 #recWay
        (r'<div class="grp"><b>按收款方式对</b><em>系统 / 平台 · 可点</em></div>\s*'
         r'<div class="led3" id="recPay">.*?(?=<div class="ckhint">)',
         '<div class="grp"><b>按收款方式对</b><em id="recWay"></em></div>\n'
         '              <div class="led3" id="recPay"></div>\n              ', 1),
        # ckhint 承诺了「点一行看客人」的不存在交互 → 换真实说明
        (r'<div class="ckhint">.*?</div>',
         '<div class="ckhint">下表是<b>系统侧记账</b>（累计已收款，按收法分桶）——' +
         '平台账单未接入，逐笔比对在电脑端做</div>', 1),
        # 差异块（假差异卡）→ 退款申请台账容器
        (r'<div class="grp"><b>差异就这 1 笔</b>.*?(?=<div class="gap">)',
         '<div class="grp"><b>退款申请</b><em id="recRefN"></em></div>\n'
         '              <div id="recRefs"></div>\n\n              ', 1),
        # 页脚「对账是怎么对的」里「标记已核 / 自动再比一次」都是不存在的能力 → 换 #recNote
        (r'<div class="gap"><div class="hh"><b>对账是怎么对的</b>.*?</p></div>',
         '<div class="gap" id="recNote"></div>', 1),
    ],
    # -----------------------------------------------------------------------
    # 营收明细（s-revdetail，2026-11-09）—— 预览稿写的是「今日实收 ¥8,420.00 / 随筛选联动」
    # 与四个来源（所有 / 开单收款 / 会员储值 / 退款），页脚还自认「演示口径，真实接口未挂」。
    # 真接口上来后要改三处：
    #   · 「导出」删掉：App 没有导出能力，留着就是死按钮；
    #   · 「会员储值」删掉：lc_member_wallet / lc_wallet_transaction 生产 **0 行**，
    #     这个来源没有真数据，挂上去只能显示 0 或假数；
    #   · data-src 改成后端真实取值 ALL / PAY / REFUND（不是预览稿自造的 ORDER / STORE）。
    # -----------------------------------------------------------------------
    "revdetail": [
        (r'<span class="act" data-act="rev-export">导出</span>', '', 1),
        (r'<div style="font-size:11\.5px;color:rgba\(244,241,233,\.6\)">今日实收 · 随筛选联动</div>',
         '<div style="font-size:11.5px;color:rgba(244,241,233,.6)" id="revLabel">今日实收</div>', 1),
        (r'id="revTotal">[^<]*</div>', 'id="revTotal">—</div>', 1),
        (r'<div class="segbar" id="revSrc">\s*'
         r'<button class="on" data-src="ALL">所有</button>\s*'
         r'<button data-src="ORDER">开单收款</button>\s*'
         r'<button data-src="STORE">会员储值</button>\s*'
         r'<button data-src="REFUND">退款</button>\s*</div>',
         '<div class="segbar" id="revSrc">\n'
         '                <button class="on" data-src="ALL">所有</button>\n'
         '                <button data-src="PAY">收款</button>\n'
         '                <button data-src="REFUND">退款</button>\n'
         '              </div>', 1),
        (r'<div class="gap"><div class="hh"><b>退费的真实链路</b>.*?</p></div>',
         '<div class="gap" id="revNote"></div>', 1),
    ],
    # -----------------------------------------------------------------------
    # 经营分析（s-bizana，2026-11-09）—— 预览稿这屏只有「截至 23:40」一个假时间和一段
    # 「10 页 60 块全部搬过来了」的自述，容器 #banaTab / #banaPane 是空的。
    # 真接口上来后：时间换成接口的 generatedAt；页脚改成「只渲染接口实际返回的块」。
    # ★ 不按预览稿的 60 块硬凑：后端没有数据来源的面板本来就不输出（规矩 302）。
    # -----------------------------------------------------------------------
    # -----------------------------------------------------------------------
    # 经营首页（s-biz，2026-11-09 第 2 批第 13 屏）—— biz 页的**默认屏**，
    # 店长点底栏「经营」第一眼就是它。预览稿整屏写死：¥8,420 / 今日 63 单 /
    # 2,140 位会员 / 待结 ¥880 / 今日 41 人 / 2 笔待审 / 对账差异 1 笔 ¥0.01 /
    # GEO 巡检差 1 次 预计 ¥0.9。后两条连数据源都不存在（平台账单 T+1 未接入、
    # GEO 是 API 采样值不承诺次数与费用），比数字过期更危险。
    #
    # 接法：四个**已上线**接口（/todo、/fission/withdraws、/board/stats、/my），
    # 零新增后端；board/stats 限 MANAGER，导购进默认屏按「店长可见」静默降级，
    # 不自己按 role 字符串猜权限（状态一律服务端裁决，规矩 309）。
    # ★ 目录里的 .cnt 数字（4/10/6/9/4/3/4）是功能项数，不是经营指标，
    #   但写死同样会过期 → 一律清空（规矩 304 同源治理）。
    # -----------------------------------------------------------------------
    "biz": [
        # ① 经营分析门头：假金额 / 假单量 → 真值容器（取 board/stats kpi，
        #    与点进去的 s-bizana 是同一个 Map，两处必然一致）
        #    注释里「全稿口径 1,286 位会员 / 待结 ¥880 / 今日 41 人 / 2 笔待审」也一并清掉：
        #    HTML 注释虽不渲染，但留着写死数字会让下一个人以为那是真实口径（机械判据会拦）。
        (r'6 个口一次摊开，数字沿用全稿口径（1,286 位会员 / 待结 ¥880 / 今日 41 人 / 2 笔待审）。',
         '6 个口一次摊开；格内数字一律由 App 接口填，取不到显示「—」。', 1),
        (r'<small>全渠道大屏 · 10 页 80 项</small>',
         '<small>与电脑端大屏同源 · 按接口返回渲染</small>', 1),
        (r'<span class="be-num"><b>¥8,420</b><span>今日 63 单</span></span>',
         '<span class="be-num"><b id="bzAmt">—</b><span id="bzOrd">今日 — 单</span></span>', 1),
        # ② 知遇会员标题 + 六格数字 → 容器。只有分红 / 裂变 / 提现有真数据源，
        #    会员档案与入会会员 App 无总数接口（/members 只回最近 20 条）→ 保持「—」
        (r'<small>297 入会 · 6 项后台管理</small>',
         '<small id="bzZySub">—</small>', 1),
        (r'(<button data-go="members"><b>会员档案</b>)<em>2,140 位</em>',
         r'\1<em id="bzMem">—</em>', 1),
        (r'(<button data-go="charge" data-zt="members"><b>入会会员</b>)<em>5 位在册</em>',
         r'\1<em id="bzIn">—</em>', 1),
        (r'(<button data-go="charge" data-zt="settle"><b>分红结算</b>)<em>待结 ¥880</em>',
         r'\1<em id="bzDiv">—</em>', 1),
        (r'(<button data-go="charge" data-zt="fission"><b>会员裂变</b>)<em>今日 41 人</em>',
         r'\1<em id="bzFis">—</em>', 1),
        (r'(<button class="al" data-go="charge" data-zt="withdraw"><b>提现审核</b>)'
         r'<em class="wdpend">2 笔待审</em>',
         r'\1<em class="wdpend" id="bzWd">—</em>', 1),
        # ③ 七个 hub 的写死功能项数清空 + 「12 人」去掉（由 page-biz.js 目录按 DOM 算的同款治理）
        (r'<span class="cnt">\d+</span>', '<span class="cnt"></span>', 7),
        (r'<li>门店与员工 · 12 人</li>', '<li>门店与员工</li>', 1),
        # ④ 「今日需要你决定」三条假数据（对账差异 / 内容待审 / GEO 巡检）
        #    → 真实待办容器 + 页脚口径说明
        (r'<div class="grp"><b>今日需要你决定</b><em>3</em></div>\s*'
         r'<button class="entry" data-go="rec">.*?</button>\s*'
         r'<button class="entry" data-go="pipe">.*?</button>\s*'
         r'<button class="entry" data-agent="GEO">.*?</button>',
         '<div class="grp"><b>今日需要你决定</b><em id="bzTodoN">—</em></div>\n'
         '              <div id="bzDecide"></div>\n'
         '              <div class="gap" id="bzNote"></div>', 1),
    ],
    "bizana": [
        (r'id="banaAt">截至 23:40</span>',
         'id="banaAt">—</span>'
         '<span id="banaScope" style="margin-left:6px;color:var(--sub-2);font-size:10px"></span>', 1),
        (r'<div class="bana-note">.*?</div>', '<div class="bana-note" id="banaNote"></div>', 1),
    ],
    # -----------------------------------------------------------------------
    # 提现审核（s-cash，2026-11-09 第 2 批第 14 屏）—— 四个后端接口 10-18 就齐了，
    # 预览稿的 #cashHead / #cashPend / #cashDone 本来就是空容器（等 JS 填），
    # 所以这屏**没有假数字可清**，只有两处口径要改：
    #   ① 「已处理 最近 3 天」是假口径：后端 /withdraws 是全量按 createdAt 倒序，
    #      审核场景隐藏历史反而危险 ⇒ 改成「全部 N 笔」由脚本填。
    #   ② 说明块加 id，让 topbar 那个原本死掉的「提现规则」按钮能真的收起/展开。
    # 说明块讲的是真接口 / 真打款（含 ≥2,000 实名、openid、remark 必填），
    # 一个字都不删 —— 那是产品口径，不是预览稿数据。
    # -----------------------------------------------------------------------
    "cash": [
        (r'<div class="grp"><b>已处理</b><em>最近 3 天</em></div>',
         '<div class="grp"><b>已处理</b><em id="cashDoneN">—</em></div>', 1),
        (r'<div class="gap"><div class="hh"><b>这屏是谁提谁的钱</b>',
         '<div class="gap" id="cashRule"><div class="hh"><b>这屏是谁提谁的钱</b>', 1),
    ],
    # -----------------------------------------------------------------------
    # 第 2 批最后 3 屏（2026-11-09）：从「设计稿演示态」换成接真实 App 接口的屏。
    # 三屏的 #aipBody / #newBody / #pzList 本来就是预览稿留给脚本的空容器或演示行，
    # 所以这里只做增量：清掉假数字与「设计稿数据」横幅（横幅由移出
    # STATIC_SCREEN_BATCH 实现）、删掉演示件、把口径说明换成空容器由 page-*.js 填。
    # 保留所有原有 DOM id / class 与样式类，不整屏重写。
    # -----------------------------------------------------------------------
    #
    # 单据文本解析（s-aierp）：预览稿的自我描述是「语音 / 拍照 OCR / 视频抽帧 /
    # 低置信度 < 90% / 接口待建」，四条全是假能力或已过时结论。真接口是**确定性
    # 文本解析**（POST /merchant/api/app/inventory/ai-parse），所以：
    #   · 标题「AI 录入」→「单据文本解析」；
    #   · 三个 file input（aipCam / aipCamV / aipAlbum）整块删掉，不留点了没反应的入口；
    #   · 口径段换成 #aipNote 空容器，由 page-aierp.js 写「文本解析，非 OCR / 非大模型」。
    "aierp": [
        (r'<h1>AI 录入</h1>', '<h1>单据文本解析</h1>', 1),
        (r'\s*<input type="file" id="aipCam"[^>]*>\s*'
         r'<input type="file" id="aipCamV"[^>]*>\s*'
         r'<input type="file" id="aipAlbum"[^>]*>', '', 1),
        (r'<div class="gap" style="margin-top:10px">\s*'
         r'<div class="hh"><b>AI 录入的后端真相</b>.*?</p>\s*</div>',
         '<div class="gap" style="margin-top:10px" id="aipNote"></div>', 1),
    ],
    #
    # 手动建单（s-erpnew）：预览稿口径段写着「App 端建单接口尚未实现，这里是演示态」，
    # 本轮起三个写接口都上线了，留着就是撒谎。顶栏「改用 AI」原来挂 data-newai
    # （演示脚本用的死属性），改成真能跳到 s-aierp 的 data-go，并给它一个 id 让
    # page-erpnew.js 在运行时按当前页签补 data-doc。
    "erpnew": [
        (r'<span class="act" data-newai="1">改用 AI</span>',
         '<span class="act" id="newAi" data-go="aierp">改用文本解析</span>', 1),
        (r'<div class="gap" style="margin-top:10px">\s*'
         r'<div class="hh"><b>手动建单的后端真相</b>.*?</p>\s*</div>',
         '<div class="gap" style="margin-top:10px" id="newNote"></div>', 1),
    ],
    #
    # 价格专区（s-pricezone）：预览稿整屏假数据 —— 雷达「3 个 / 2 启用 / 1 停用」、
    # 三条演示专区（99 元专区 / 学生专区 / 清仓特价）、「给专区挂商品」「看到 99 而
    # 收银收 199」这类假价格。接真数据后：
    #   · 雷达 / 列表 / 范围说明 / 页脚四块全换成空容器，由 page-pricezone.js 渲染；
    #   · 顶栏「＋ 新建」的 data-mknew（演示件死属性）→ data-pzact="new" 真表单入口；
    #   · 新增 #pzMsg（服务端 message 原文卡片）、#pzForm（新建/编辑表单）。
    # ★ #pzScope 只放服务端返回的 scopeNote 原文，页面不许改写、不许隐藏。
    "pricezone": [
        (r'(<h1>价格专区</h1>)<button class="act" data-mknew="ZONE">＋ 新建</button>',
         r'\1<button class="act" data-pzact="new">＋ 新建</button>', 1),
        (r'<div class="radar" style="grid-template-columns:repeat\(3,1fr\)">[\s\S]*?'
         r'<div><div class="k">停用</div><div class="v">1</div><div class="d">DISABLED</div></div>\s*</div>',
         '<div class="radar" style="grid-template-columns:repeat(3,1fr)" id="pzStat"></div>', 1),
        (r'<div class="grp"><b>专区列表</b><em>排序号小的在前</em></div>\s*'
         r'<div class="block" style="padding:4px 14px" id="pzList">[\s\S]*?\n              </div>',
         '<div class="grp"><b>专区列表</b><em id="pzCnt">—</em></div>\n'
         '              <div id="pzMsg"></div>\n'
         '              <div id="pzForm"></div>\n'
         '              <div class="block" style="padding:4px 14px" id="pzList"></div>', 1),
        (r'<div class="block" style="padding:12px 14px; border-color:#c9a35a; '
         r'background:var\(--seal-soft\)">[\s\S]*?\n              </div>',
         '<div id="pzScope"></div>', 1),
        (r'<div class="gap"><div class="hh"><b>要真能用还差什么</b>[\s\S]*?</p></div>',
         '<div class="gap" id="pzNote"></div>', 1),
    ],
    # s-mkt（仍是第 3 批静态屏、带设计稿横幅）有一条专区目录副标题写着
    # 「3 个专区 · 只有名字」—— 这是描述本轮已接真数据那屏的写死数字。
    # s-all 的同款副标题由 patch_all_dir 统一清空，这一条不在 s-all 里，单独清。
    # 只换文字、不动结构与 data-go（规矩 318：数字不许留在 HTML 里等人抄回去）。
    "mkt": [
        (r'(<button class="entry" data-go="pricezone"><span class="ic">价</span>'
         r'<span class="tx"><b>价格专区</b>)<small>3 个专区 · 只有名字</small>',
         r'\1<small>专区名称与排序</small>', 1),
    ],
}

# ---------------------------------------------------------------------------
# 「全部功能」目录（s-all）的副标题：只许写功能描述，不许写数字
# ---------------------------------------------------------------------------
# 为什么单独一张表：s-all 是唯一一屏「有渲染脚本但没有横幅」的屏（它有前端搜索过滤，
# 被判为可用屏）。可它的 63 条副标题全是预览稿硬编码 —— 「11 单今日」「在售 486 · 下架 12」
# 「本月待结 ¥3,240」「提及率 41%」…… 条目点进去是真页，副标题却给了一个假总数，
# 这比整屏假数据更隐蔽（用户会拿目录页当概览看）。
#
# 处理原则：
#   ① **数字一律不许留**。要表达「这功能干什么」，不要表达「现在有多少」——
#      数量属于屏内数据，由 page-*.js 从接口取；取不到就不显示，不是拿设计稿凑。
#   ② 分组计数（<em>N</em>）、总数（topbar）、组数（搜索框徽标）全部清空，改由
#      page-biz.js 在进屏时按 DOM 算 —— 写死的计数一定会过期（本次实测：topbar 写 61，
#      实际 63 条；「系统设置」写 7，实际 6 条）。
#   ③ 新增条目必须在 ALL_DIR_SUB 里登记，否则 FATAL。宁可报错，也不让一条带数字的
#      副标题悄悄混进目录。
ALL_DIR_SUB = {
    "全渠道运营大屏": "经营雷达",
    "订单管理": "今日单量与状态",
    "加工管理": "待加工与已完工",
    "评论管理": "评价与回复",
    "退款管理": "退款申请与审核",
    "扫一扫": "顾客码开单 · 会员礼包核销",
    "会员数据": "会员档案与画像",
    "导购开单 · 智能开单": "走 AI 入口，先选 Agent",
    "导购业绩报表": "按导购看业绩",
    "导购佣金结算": "佣金规则与结算单",
    "试戴会话管理": "未开单顾客池",
    "试戴记录统计": "按日汇总",
    "试戴屏保媒体": "屏保素材与投放",
    "脸型推荐": "按脸型推荐镜架",
    "商品列表": "在售与下架商品",
    "配镜套餐": "套餐组合与定价",
    "品牌管理": "品牌与授权",
    "分类管理": "品类层级",
    "入库管理": "本店入库单 · 只读",
    "出库管理": "加工领用 / 报损",
    "盘点管理": "扫条码盘库、提交盘点单",
    "库存总览": "账面数与安全库存",
    "待确认入库": "待确认入库单",
    "店铺模板": "模板库与套用",
    "页面装修": "模块排序 + 换图",
    "图片空间": "拍照直传",
    "店铺配置": "营业信息与开关",
    "开盲盒": "让利口径公开",
    "营销概览": "结果先行 · 工具入口",
    "活动中心": "建单 → 审核 → 发布 → 进行 → 结算",
    "新建活动": "五步向导 · 秒杀/拼团/券/多副折扣",
    "还差什么": "缺口清单",
    "优惠券": "券模板与状态",
    "优惠券记录": "领取与核销明细",
    "秒杀活动": "场次与库存",
    "拼团活动": "在售拼团",
    "拼团管理": "成团进度",
    "知遇会员裂变": "裂变拉新",
    "多副折扣": "阶梯规则",
    "首单折扣": "新客首单规则",
    "价格专区": "专区与选品",
    "财务概览": "今日实收 · 本月结构",
    "收款流水": "微信 / 支付宝 / 现金 / 刷卡",
    "知遇会员": "扫码收款",
    "财务对账": "收款汇总 · 退款台账",
    "对账单": "平台出单 · 门店只读",
    "顾客消费明细": "按人归因 · 手机号合并账号",
    "提现审核": "提现申请",
    "知遇会员结算": "分润台账",
    "AI 数字员工中心": "岗位与产出",
    "内容创作流水线": "流水线与审核",
    "放行台": "待拍板与排除项",
    "内容监测": "发布结果聚合",
    "自动化任务": "调度与执行历史",
    "内容分发": "六平台发布台账",
    "成员管理": "成员 / 微信绑定",
    "GEO 巡检": "API 口径采样",
    "Agent 营销管理": "发送单只登记",
    "员工微信绑定": "扫码绑定",
    "模型充值": "额度与充值记录",
    "门店与员工": "本店员工名单",
    "角色权限管理": "角色与人数",
    "字典配置": "字典项维护",
    "系统参数": "参数维护",
    "监控日志": "操作日志",
}


def patch_discount_entry(blk):
    """把折扣两条目录入口的「要落哪个页签」交给壳的 data-tab。

    预览稿里「首单折扣」入口挂的是 data-mktt="discount:first" —— 那是预览稿**演示脚本**
    用的标记（拆页后演示脚本被剥掉，这属性就变成死属性）。壳只认 EXTRA_ATTRS 里的
    data-tab 并把它塞进 __screenParams.tab，所以点「首单折扣」会落在多副页签上，
    用户会以为点错了入口。这里换成 data-tab，让两个入口各落各的页签，
    同时支持深链 #s-discount&tab=first。

    「多副折扣」那条原本不带参数，显式补 data-tab="multi"：以后若默认页签改成首单，
    它不该跟着变。负向断言 (?! data-tab) 保证刚补过的不会再被补一次。

    作用于**所有屏**（biz 营销中心首页 1 处、mkt 营销屏 2 处、all 目录 2 处），
    不止 s-all —— 只在目录里改，营销中心点进去仍然是错页签。
    """
    blk = blk.replace('data-mktt="discount:first"', 'data-tab="first"')
    blk = re.sub(r'data-go="discount"(?! data-tab)',
                 'data-go="discount" data-tab="multi"', blk)
    return blk


def patch_all_dir(blk):
    """重写 s-all 每条副标题 → 只留功能描述；计数全部清空交给前端算。"""
    seen = []

    def fix(m):
        btn = m.group(0)
        tm = re.search(r'<b>([^<]+)</b>', btn)
        if not tm:
            return btn
        title = tm.group(1)
        seen.append(title)
        if title not in ALL_DIR_SUB:
            sys.exit(f"FATAL: s-all 条目「{title}」没在 ALL_DIR_SUB 登记副标题 —— "
                     f"新条目必须显式写明做什么，不许填数字")
        sub = ALL_DIR_SUB[title]
        out = re.sub(r'<small[^>]*>[\s\S]*?</small>', '', btn)
        if sub:
            out = out.replace('</b></span>', '</b><small>' + sub + '</small></span>', 1)
        return out

    blk = re.sub(r'<button class="entry"[^>]*>[\s\S]*?</button>', fix, blk)
    if len(seen) != len(set(seen)):
        sys.exit("FATAL: s-all 有重复标题 —— ALL_DIR_SUB 按标题取值，重名会串副标题")

    # 分组计数 / 总数 / 组数：清空，由 page-biz.js 进屏时按 DOM 算（写死必然过期）
    blk, n_em = re.subn(r'(<div class="grp"[^>]*><b>[^<]+</b>)(?:<em>[^<]*</em>)?',
                        r'\1<em></em>', blk)
    blk, n_top = re.subn(r'(<h1>全部功能</h1>)<span class="act">[^<]*</span>',
                         r'\1<span class="act" id="allCnt"></span>', blk)
    blk, n_badge = re.subn(r'(<input placeholder="搜功能[^>]*>)\s*<span class="n">[^<]*</span>',
                           r'\1\n                <span class="n"></span>', blk)
    if not (n_em and n_top and n_badge):
        sys.exit(f"FATAL: s-all 计数清理未命中（grp={n_em} top={n_top} badge={n_badge}）")
    bad = re.findall(r'<small[^>]*>([^<]*[0-9¥%][^<]*)</small>', blk)
    if bad:
        sys.exit(f"FATAL: s-all 副标题仍有数字：{bad}")
    return blk


# ---------------------------------------------------------------------------
# 静态屏横幅：哪些屏还是预览稿的写死数据，必须自己说出来
# ---------------------------------------------------------------------------
# 为什么要有这个：biz.html 的 27 屏 + ai.html 的数字员工 6 屏，HTML 是预览稿原样搬来的，
# 里面的流水、账单、佣金、库存全是写死的。它们不是死链 —— 页面能打开、数字看着像真的，
# 这比点进去一片空白危险得多（空屏用户知道坏了，假数字用户会拿去做决策）。
#
# 处理原则：
#   ① 不删内容。这些静态块是第 2/3 批接真数据时的布局参照，删了还得从预览稿重新捞。
#   ② 加一条固定横幅（topbar 之下、scroll 之上，不随内容滚动），写清三件事：
#      这是设计稿数据、第几批上线、现在该去哪做。
#   ③ 接完一屏就把它的 id 从这里删掉 —— 横幅是「未完成」的标记，不是装饰。
#      名单里的 id 在 HTML 里必须命中，否则 FATAL（防止屏改名后横幅静默消失）。
#
# 键 = 屏 id（不含 s- 前缀，与 SCREEN_PATCHES 同粒度）；值 = 批次号。
# 唯一判据：**屏内容是否由 page-*.js 在 screen:enter 时渲染**。没有渲染逻辑的一律算未接，
# 不逐屏人肉判断「这个数字像不像真的」—— 那是最容易自我说服的地方（s-ai 那屏写着
# GEO 提及率 41%、扣费 ¥0.86，看着极像真数据，实际全是预览稿硬编码）。
STATIC_SCREEN_BATCH = {
    # ---- 第 2 批：店长高频（经营分析 / 财务 / 进销存 / 员工 / 价区）----
    # bizana（经营分析）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/board/stats，与 PC「全渠道运营控制大屏」**共用同一个
    # MerchantBoardStatsController.statsFor()**，两处数字必然一致；后端没数据来源的面板
    # 不输出，前端不补 0（只读，限 MANAGER）。
    # biz（经营首页）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/todo + /fission/withdraws + /board/stats + /my，
    # 四个已上线接口、零新增后端。board/stats 限 MANAGER ⇒ 导购静默降级「店长可见」。
    # ★ 它是 biz 页默认屏（class="screen on"），脚本加载时就得拉，不能等 screen:enter。
    # cash（提现审核）已接真数据（2026-11-09 第 2 批第 14 屏）→ 已移出本表：
    # GET /fission/withdraws + /withdraws/{id} + POST /{id}/pay + /{id}/reject，
    # 四个接口 2026-10-18 就齐了、app-core 四个方法也在，缺的只是渲染脚本。
    # ★ pay 是**真发起微信商家转账**，不是改状态：进屏无条件重拉（防重复放款）、
    #   写权限由服务端 403 裁决不按 role 预判、结果只显示服务端 message 原文
    #   （受理中 / 等用户确认收款 ≠ 已打款成功）、驳回原因必填且失败信息留痕。
    #   目录那颗写死的「2 笔待审」（.wdpend[data-suf]）由 page-cash.js 联动。
    # rec（财务对账）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/finance/recon（系统侧累计汇总 + lc_store_refund 退款申请台账，
    # 平台账单未接入、差异比对不做、不造数，只读，限 MANAGER）。
    # fin（财务概览）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/finance/overview（今日实收 lc_payment_record 按平台 +
    # 本月收入结构订单三组件 + CREATED 待处理计数，只读，限 MANAGER）。
    # paylist（收款流水）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/payments（lc_payment_record，只读，限 MANAGER），
    # 合计只算 PAID，CREATED/REFUNDED 单独计数不进合计。
    # bills（对账单）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/settlements（lc_settlement，平台出单、门店只读，限 MANAGER）。
    # revdetail（营收明细）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/finance/revenue（lc_payment_record PAID + lc_store_refund
    # 申请口径，UNION ALL 库里分页并显式 ORDER BY，只读，限 MANAGER）。
    # revcust（顾客消费明细）/ recdetail（消费凭证）已接真数据（2026-11-09）→ 已移出本表：
    # GET /merchant/api/app/customers（按手机号聚合）+ /customers/detail + /customers/receipt。
    # ★ 归因键是手机号不是 member_id：生产实测同一手机号挂 4 个账号，按账号聚合会把人拆成 4 行。
    # ★ 金额口径与财务概览同源（total_amount + PAID/COMPLETED/SHIPPED），退款按全部状态求和。
    #
    # discount（折扣）已接真数据（2026-11-09）→ 已移出本表：GET /merchant/api/app/discounts
    # + PUT /discounts/first-order。★ 两个页签成熟度差很远，页面上必须讲清：
    #   多副折扣（lc_multi_discount）生产 0 行，且**开单结算不读这张表** ⇒ 只读、不给写；
    #   首单折扣（lc_first_order_discount）真生效（线上商城 + 门店开单两处都读）⇒ 可改。
    # ★ 「生效中」不许写死：生产这家店 enabled=1 但 end_time=2026-10-31 已过期，
    #   预览稿那句「生效中 · 截止 2026-12-31」是假数据。
    "scanx": 2,
    # staff 已接真数据（2026-11-09，GET /merchant/api/app/staff）→ 已移出本表。
    # scan（扫码盘点）已接真数据（2026-11-09）→ 已移出本表：读用既有 /products，
    # 写用新增 POST /merchant/api/app/stocktake（只建 DRAFT，账面数由 PC 端复核后改）。
    # erp（进销存列表）已接真数据（2026-11-09）→ 已移出本表：
    # 读用新增 GET /merchant/api/app/inventory/orders（IN/OUT/PD 三张单据），
    # 「库存」页签读 /products（本轮补了 safetyStock）。**只读**，写仍在 PC 端。
    # erpnew / aierp / pricezone 已接真数据（2026-11-09）→ 已移出本表：
    #   erpnew 手动建单：POST /merchant/api/app/inventory/inbound|outbound + /stocktake
    #   aierp  单据文本解析：POST /merchant/api/app/inventory/ai-parse（确定性文本解析，
    #          非 OCR / 非大模型）→ 结构化草稿 → 复用 erpnew 的同一落库路径
    #   pricezone 专区列表 / 新建编辑 / 启停：GET|POST /merchant/api/app/price-zones[/{id}/toggle]
    # ★ 三屏的预览稿假数字与「设计稿数据」横幅都由 SCREEN_PATCHES / 移出本表清掉，
    #   page-biz.js 的 READY 也同步加了三项 —— test_page_banner.js 的核心不变式
    #   （无横幅屏 == READY 白名单）必须继续成立。
    # ---- 第 3 批：营销 / 盲盒 / 装修 / 系统 / 内容分发 / 数字员工 ----
    "mkt": 3, "mktc": 3, "mktnew": 3, "mktgap": 3, "mktflow": 3,
    "mktaudit": 3, "mktpub": 3, "mktbuy": 3,
    "coupon": 3, "seckill": 3, "groupbuy": 3, "box": 3, "boxdraw": 3,
    "deco": 3, "charge": 3, "sys": 3, "publish": 3,
    # ai / airoster / aiconf：全是硬编码数字（s-ai 甚至写着 GEO 提及率 41%、扣费 ¥0.86），必须标。
    # aipick 故意**不在此列**：它是「AI 历史 + 今天想做什么」的入口壳，是 s-chat（智能开单）
    # 唯一入口，且没有金额/业绩类假数字。给入口壳标「第 3 批上线」并变灰，等于用治理假数据
    # 的名义把已经能用的 AI 开单堵死 —— 治理动作不能损害已交付的能力。
    "ai": 3, "airoster": 3, "aiconf": 3,
    "agenttask": 3, "monitor": 3, "aimember": 3,
    "wxagent": 3, "wxwork": 3, "techop": 3,
    # ---- 第 4 批：C 端承接（顾客侧，静态价格最危险）----
    "cact": 4, "cgroup": 4, "corder": 4, "cpaid": 4,
}

# B 端文案：对店员/店长说话 —— 说清「能不能用」和「现在去哪做」。
# 长度控制在 26 字内：390px 屏上横幅若撑到三行（≈70px），用户会直接无视，等于没标。
DG_BANNER_B = (
    '<div class="dgbar" data-batch="{n}" role="note">'
    '<b>设计稿数据</b><span class="dgbt">第 {n} 批上线</span>'
    '<em>本页为排版示例，数字不能用于对账。请用电脑端操作。</em>'
    '</div>'
)
# C 端文案：对顾客说话 —— 不能说「第 4 批」这种内部术语，也不能提电脑端后台
DG_BANNER_C = (
    '<div class="dgbar" data-batch="{n}" role="note">'
    '<b>设计稿</b><span class="dgbt">未开放</span>'
    '<em>本活动页尚未开放，价格、库存与优惠均非真实数据。</em>'
    '</div>'
)


def inject_static_banner(sid, blk, audience="b"):
    """未接真数据的屏：在 topbar 之后插一条固定横幅。锚点未命中即 FATAL。

    锚点选 `<div class="screen" id="s-X"><div class="topbar">...</div>`：
    topbar 内不含嵌套 div（已逐屏核过），非贪婪匹配到第一个 </div> 就是 topbar 结束。
    """
    n = STATIC_SCREEN_BATCH.get(sid)
    if not n:
        return blk
    tpl = DG_BANNER_C if audience == "c" else DG_BANNER_B
    rx = (r'(<div class="screen[^"]*" id="s-' + re.escape(sid) +
          r'">\s*<div class="topbar">[\s\S]*?</div>)')
    new_blk, cnt = re.subn(rx, lambda m: m.group(1) + "\n" + tpl.format(n=n),
                           blk, count=1)
    if cnt != 1:
        sys.exit(f"FATAL: 静态屏横幅未插入 s-{sid} —— topbar 锚点未命中，屏结构可能已变")
    return new_blk


PAGE_OVERRIDES = """/* ==== 页面级覆盖（split 生成）：真实 App 全屏，替换 390px 机身演示 ==== */
html, body { height: 100%; margin: 0; background: var(--paper); }
body { color: var(--ink); }
.device { width: 100%; max-width: 100%; height: 100%; border-radius: 0;
  box-shadow: none; }
.device-inner { border-radius: 0; }
.notch { display: none; }
.statusbar { display: none; }
/* 单据段关键词筛选（page-orders.js 动态注入，预览稿 fbar 只有按钮没有输入框） */
.fbar input[type="search"] { flex: 1; min-width: 0; height: 28px; border-radius: 7px;
  border: 1px solid var(--line); background: var(--card); color: var(--ink);
  font-size: 12px; padding: 0 10px; outline: none; }
.fbar input[type="search"]:focus { border-color: var(--ink); }
/* AI 开单草稿卡：缺项提示与「已齐」提示（page-ai.js 动态注入，预览稿没有这两个态） */
.extract .extract-miss { margin-top: 8px; font-size: 11.5px; line-height: 1.6;
  color: var(--seal); background: rgba(166,58,46,.07); border-radius: 7px; padding: 6px 8px; }
.extract .extract-ok { margin-top: 8px; font-size: 11.5px; line-height: 1.6;
  color: var(--jade); background: rgba(30,120,90,.07); border-radius: 7px; padding: 6px 8px; }
.extract[data-stale="1"] { opacity: .55; }
/* 试戴屏：静态排序说明（预览稿是「按停留时长 ›」链接，接口只有 createdAt 一种排序） */
.tyord { margin-left: auto; font-size: 11px; color: var(--sub-2); font-family: var(--mono); }
/* 空态第二行说明（.mempty span）：预览稿里是 inline，紧跟主文案后面，
   于是「本店还没配阶梯」+「配了也暂不生效」渲染成「本店还没配阶梯配了也暂不生效」，
   两句话粘成一句（2026-11-09 折扣屏本地截图发现；page-members.js / page-goods.js
   的空态是同样写法，同病）。块级化是一处修全站，比每个调用点各加 <br> 干净。 */
.mempty span { display: block; }

/* 支付方式网格（.ledger）：预览稿写死 repeat(4,1fr)，但 1fr 的隐式 min-width 是 auto，
   金额 6820.03 这类等宽数字会把列撑宽，四格总宽超出 390px 屏、最右一格被切掉
   （2026-11-09 本地实测截图复现）。改成 minmax(0,1fr) 让列可以真正压缩，
   cell 自己再 min-width:0，长数字才收得住。列数由 page-*.js 按数量给（最多 3）。 */
.ledger { grid-template-columns: repeat(4, minmax(0, 1fr)); }
.ledger > div { min-width: 0; text-align: center; }
.ledger > div .n { font-family: var(--mono); font-size: 15px; font-weight: 600;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ledger > div .l { font-size: 10.5px; color: var(--sub-2); margin-top: 2px;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
/* 试戴屏：真实口径说明块（替换预览稿写死的 converted 说明） */
#tyNote { font-size: 11px; color: var(--sub-2); line-height: 1.6; margin: 14px 2px 4px; }
#tyNote b { color: var(--sub); font-weight: 600; }
#tyNote code { font-family: var(--mono); font-size: 10.5px; }
/* 试戴屏：记录统计 tab 的数字格（3 列，无图表 —— 明细聚合无接口） */
.tygrid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin-bottom: 10px; }
.tygrid .cell { background: var(--card); border: 1px solid var(--line); border-radius: var(--r-l);
  padding: 12px 10px; text-align: center; }
.tygrid .cell b { display: block; font-family: var(--mono); font-size: 22px; font-weight: 600; line-height: 1.2; }
.tygrid .cell span { display: block; font-size: 10.5px; color: var(--sub-2); margin-top: 3px; }
/* 我的屏：身份卡的角色标签（不能复用 .lv —— 那是进度条） */
.merole { font-family: var(--mono); font-size: 10.5px; font-weight: 500; letter-spacing: .04em;
  color: rgba(244,241,233,.82); border: 1px solid rgba(244,241,233,.32);
  border-radius: 5px; padding: 1px 6px; line-height: 1.5; align-self: center; }
/* 我的屏：业绩 2×2 数字格 */
.megrid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.megrid .cell { background: var(--card); border: 1px solid var(--line);
  border-radius: var(--r-l); padding: 12px 12px 11px; }
.megrid .cell b { display: block; font-family: var(--mono); font-size: 19px; font-weight: 600;
  line-height: 1.25; letter-spacing: -.01em; }
.megrid .cell b i { font-style: normal; font-size: 11px; font-weight: 500; color: var(--sub); margin-left: 2px; }
.megrid .cell span { display: block; font-size: 10.5px; color: var(--sub-2); margin-top: 3px; }
/* 我的屏：口径说明块（业绩/权限取不到或不能直出的原因） */
.menote { font-size: 11px; color: var(--sub-2); line-height: 1.65; margin: 14px 2px 4px; }
.menote b { color: var(--sub); font-weight: 600; }
.menote code { font-family: var(--mono); font-size: 10.5px; }
.menote + .menote { margin-top: 8px; }
/* 我的屏：改密弹层（不新开页面 —— 生产 change-password.html 用的是旧版 app.css 类名，
   与预览稿皮肤不兼容；弹层只依赖本文件的类，样式不会串） */
.memask { position: fixed; inset: 0; z-index: 96; display: flex; align-items: flex-end;
  background: rgba(18,20,23,.45); }
.mecard { width: 100%; box-sizing: border-box; background: var(--paper);
  border-radius: 20px 20px 0 0; padding: 18px 16px 22px; }
.mecard h3 { margin: 0 0 5px; font-size: 16px; font-weight: 600; letter-spacing: -.01em; }
.mecard p { margin: 0 0 10px; font-size: 11.5px; color: var(--sub); line-height: 1.55; }
.mecard label { display: block; font-size: 11.5px; color: var(--sub); margin: 9px 0 4px; }
.mecard input { width: 100%; box-sizing: border-box; height: 42px; border: 1px solid var(--line);
  border-radius: 9px; background: var(--card); color: var(--ink); font-size: 14px;
  padding: 0 12px; outline: none; }
.mecard input:focus { border-color: var(--ink); }
.mecard .mebtn { display: flex; gap: 8px; margin-top: 15px; }
.mecard .mebtn .btn { height: 44px; }
/* 商品屏：搜索条贴在 scroll 内边距里，别再叠加一层 16px 缩进 */
#s-goods .fbar { padding-left: 0; padding-right: 0; }
/* 商品详情弹层的信息行（.kv 在预览稿里有两套互相冲突的定义，不复用） */
.gdrow { display: flex; justify-content: space-between; gap: 12px; padding: 7px 0;
  border-bottom: 1px dashed var(--line-2); font-size: 12.5px; }
.gdrow:last-child { border-bottom: 0; }
.gdrow > span:first-child { color: var(--sub); flex: none; }
.gdrow > span:last-child { color: var(--ink); text-align: right;
  font-family: var(--mono); font-size: 12px; }
/* 全部功能目录：未接 App 的条目置灰 + 批次上色（page-biz.js 打 data-pending） */
.entry[data-pending] { opacity: .58; }
.entry[data-pending] .tx small { color: var(--amber); }
/* 静态屏横幅：未接真数据的屏自己说清楚（生成期注入，见 STATIC_SCREEN_BATCH）
   压在 topbar 之下、scroll 之上，flex:none 所以不随内容滚动。
   暖琥珀而非红：这是「还没做完」，不是「出错了」。 */
.dgbar { flex: none; display: flex; flex-wrap: wrap; align-items: center; gap: 6px;
  margin: 0 16px 8px; padding: 7px 10px; border-radius: var(--r-s);
  background: var(--amber-soft); border: 1px solid #e6d6ac; }
.dgbar b { flex: none; font-size: 10px; font-weight: 600; letter-spacing: .04em;
  color: #fffdf8; background: var(--amber); border-radius: 4px; padding: 1px 5px; }
.dgbar .dgbt { flex: none; font-family: var(--mono); font-size: 10.5px; color: var(--amber); }
.dgbar em { flex: 1 0 100%; font-style: normal; font-size: 11px; line-height: 1.5; color: #6b4d10; }
/* 经营分析（page-bizana.js）：预览稿是 390px 演示机身，真机全屏下
   ① 头部「全渠道运营 · 截至 · 维度 · N 项指标」会被挤成一条一列 → 允许整块换行；
   ② KPI 卡需要双列网格。注意 .led3 是「卡片列表容器」不是网格容器，
      往它身上套 grid-template-columns 不生效（display 仍是 block），必须自带 display:grid。 */
.bana-top { flex-wrap: wrap; row-gap: 2px; }
.bana-top > * { white-space: nowrap; }
.bana-kpi { display: grid; grid-template-columns: repeat(2, 1fr); gap: 8px; }
"""

ROUTES_JS = """// screens.js —— App 物理页导航壳（由 _tools/split_app_pages.py 生成，勿手改；
// 屏归属真源 _app_v2/_nav_map.json，改归属改 gen_nav_map.py 重跑两份）
(function () {
  var NAV_SCREENS = __NAV_JSON__;
  var PAGE = (location.pathname.split('/').pop() || 'home.html').toLowerCase();
  var DEFAULT = window.__APP_DEFAULT__ || null;
  var EXTRA = __EXTRA_JSON__;

  /* 跨页跳转出口：优先 AppGo（app-core.js 提供，自动加 ?v= 时间戳，
     避开 WebView 缓存旧版页面的坑）；页面没加载 app-core 时退回 location.href */
  function jump(url) {
    if (typeof AppGo === 'function') AppGo(url);
    else location.href = url;
  }

  function entry(id) { return NAV_SCREENS['s-' + id]; }
  function pageOf(id) {
    var e = entry(id);
    if (!e) return null;
    if (e.tab === 'c') return id + '.html';   // C 端承接：一屏一页
    return e.page;
  }
  function tabOf(id) { var e = entry(id); return e ? e.tab : null; }

  function paramsFrom(el) {
    var p = {};
    if (!el) return p;
    EXTRA.forEach(function (a) {
      var v = el.getAttribute(a);
      if (v) p[a.slice(5)] = v;
    });
    return p;
  }
  function hashFor(id, params) {
    var h = '#s-' + id, qs = [];
    Object.keys(params || {}).forEach(function (k) {
      qs.push(k + '=' + encodeURIComponent(params[k]));
    });
    return qs.length ? h + '&' + qs.join('&') : h;
  }

  function activate(id, params, push) {
    var target = document.getElementById('s-' + id);
    if (!target) return false;
    var screens = document.querySelectorAll('.screen');
    for (var i = 0; i < screens.length; i++) screens[i].classList.remove('on');
    target.classList.add('on');
    var t = tabOf(id);
    var btns = document.querySelectorAll('#tabbar button');
    for (var j = 0; j < btns.length; j++) {
      var go = btns[j].getAttribute('data-go');
      btns[j].classList.toggle('on', go === (t === 'ai' ? 'aipick' : t));
    }
    window.__screenParams = params || {};   // 供后续屏内脚本读段位/tab 参数
    window.__screenId = id;
    // 广播进屏事件：页内脚本靠这个在「切换到本屏」时渲染自己的内容
    // （历史做法是各脚本自己抓点击，深链/返回时抓不到 → 空白屏）
    try {
      if (typeof CustomEvent === 'function' && typeof document.dispatchEvent === 'function') {
        document.dispatchEvent(new CustomEvent('screen:enter', {
          detail: { id: id, params: params || {} }
        }));
      }
    } catch (e) { /* 老 WebView 没有 CustomEvent：忽略，不影响导航 */ }
    if (push) history.pushState({ s: id, p: params || {} }, '', hashFor(id, params));
    window.scrollTo(0, 0);
    return true;
  }

  function parseHash() {
    var h = location.hash;
    if (!h || h.indexOf('#s-') !== 0) return null;
    var parts = h.slice(3).split('&');
    var id = parts.shift();
    var params = {};
    parts.forEach(function (p) {
      var kv = p.split('=');
      if (kv[0]) params[kv[0]] = decodeURIComponent(kv[1] || '');
    });
    return { id: id, params: params };
  }

  document.addEventListener('click', function (e) {
    var back = e.target.closest ? e.target.closest('button[data-back]') : null;
    if (back) { e.preventDefault(); history.back(); return; }
    var el = e.target.closest ? e.target.closest('[data-go]') : null;
    if (!el) return;
    var id = el.getAttribute('data-go');
    if (!id) return;
    var page = pageOf(id);
    if (page === null) { console.warn('[screens] 未登记的屏:', id); return; }
    e.preventDefault();
    var params = paramsFrom(el);
    if (page === PAGE) {
      if (!activate(id, params, true)) {
        jump(page + hashFor(id, params));  // 同页但屏缺失，兜底带参刷新
      }
    } else {
      jump(page + hashFor(id, params));
    }
  });

  window.addEventListener('popstate', function () {
    var h = parseHash();
    if (h) activate(h.id, h.params, false);
  });

  var h0 = parseHash();
  var id0 = (h0 && document.getElementById('s-' + h0.id)) ? h0.id : DEFAULT;
  if (id0 && document.getElementById('s-' + id0)) activate(id0, h0 ? h0.params : {}, false);
})();
"""


def guard_before_build():
    """运行前 fail-closed 闸门（规矩 297 / 坑 2027-01-02-03，必须在任何写操作前调用）。

    保护三件真实事故，不靠「别重跑」的口头规矩：
      1. ASSET_V 落后于线上最新版本戳 → 重跑会把全站 ?v= 打回旧值，老客户端静默失效；
      2. _live 已上线但 split-src 未回迁的皮肤/脚本 → rmtree(OUT) 会冲掉手工补丁；
      3. split-src 有未跟踪 WIP → 末轮 shutil.copyfile 无 git 过滤，会把 WIP 注入 split/。
    """
    reasons = []
    stamps = []
    if LIVE.is_dir():
        for f in sorted(LIVE.glob("*.html")):
            stamps += re.findall(r"\?v=(20\d{6}[0-9a-z]*)",
                                 f.read_text(encoding="utf-8", errors="ignore"))
    latest = max(stamps) if stamps else ""
    if latest and ASSET_V < latest:
        reasons.append(f"ASSET_V={ASSET_V} 落后于线上最新戳 {latest}（重跑会把全站 ?v= 打回旧值）")

    if LIVE.is_dir() and SRC.is_dir():
        src_names = {p.name for p in SRC.iterdir() if p.is_file()}
        js_dir = LIVE_JS if LIVE_JS.is_dir() else LIVE
        live_assets = {p.name for p in LIVE.glob("*.css")} | {p.name for p in js_dir.glob("*.js")}
        only_live = sorted(a for a in live_assets if a not in src_names)
        if only_live:
            reasons.append(
                f"_live 有 {len(only_live)} 个 split-src 未回迁的已上线皮肤/脚本 "
                f"（{', '.join(only_live[:6])}…），重跑会冲掉这些功能")

    if SRC.is_dir():
        try:
            raw = subprocess.check_output(
                ["git", "-C", str(ROOT), "ls-files", "--others", "--exclude-standard",
                 "--", "_app_v2/split-src"],
                text=True, stderr=subprocess.DEVNULL)
            untracked = [x for x in raw.splitlines() if x.strip()]
        except Exception:
            untracked = []
        if untracked:
            reasons.append(
                f"split-src 有 {len(untracked)} 个未跟踪 WIP，末轮 copyfile 无过滤会注入 split/："
                + ", ".join(untracked[:5]))

    if reasons:
        sys.exit("FATAL[BUILD-GUARD] 禁止重跑 _tools/split_app_pages.py"
                 "（真源=_app_v2/_live/，见规矩 297 / 坑 2027-01-02-03）：\n  - "
                 + "\n  - ".join(reasons)
                 + "\n  先回迁补丁、同步 ASSET_V、清理 WIP，再显式设置 LC_ALLOW_SPLIT_REBUILD=1。")
    if os.environ.get("LC_ALLOW_SPLIT_REBUILD") != "1":
        sys.exit("FATAL[BUILD-GUARD] 三项预检通过，但仍需显式 LC_ALLOW_SPLIT_REBUILD=1 才允许重建。")


def build():
    guard_before_build()
    html = PREVIEW.read_text(encoding="utf-8")
    nav = json.loads(NAV.read_text(encoding="utf-8"))
    css, prefix, tabbar, blocks = extract_parts(html)
    nav_screens = nav["screens"]
    for sid in blocks:
        if "s-" + sid not in nav_screens:
            sys.exit(f"FATAL: 预览稿有屏 s-{sid} 但 nav_map 没归档")

    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir(parents=True)

    (OUT / "app-split.css").write_text(css + PAGE_OVERRIDES, encoding="utf-8")
    routes = ROUTES_JS.replace("__NAV_JSON__", json.dumps(nav_screens, ensure_ascii=False)
                               ).replace("__EXTRA_JSON__", json.dumps(EXTRA_ATTRS))
    (OUT / "screens.js").write_text(routes, encoding="utf-8")

    def page_html(title, screen_blocks, default, with_chrome, page_js):
        sb = []
        for sid, blk in screen_blocks:
            if sid == default:
                blk = blk.replace('<div class="screen" id="s-%s"' % sid,
                                  '<div class="screen on" id="s-%s"' % sid, 1)
            sb.append(blk)
        chrome = prefix if with_chrome else '<div class="device-inner">\n'
        tabs = tabbar if with_chrome else ""
        core = (f'<script src="app-core.js?v={ASSET_V}"></script>\n'
                if with_chrome else "")
        # page_js 可为单个文件名或列表（home 页除 page-home.js 外还挂 page-members.js）
        scripts = page_js if isinstance(page_js, (list, tuple)) else ([page_js] if page_js else [])
        page_script = "".join(
            f'<script src="{s}?v={ASSET_V}"></script>\n' for s in scripts)
        return ("<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n"
                "<meta charset=\"utf-8\">\n"
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\">\n"
                f"<title>{title} · LensCabin</title>\n"
                f"<link rel=\"stylesheet\" href=\"app-split.css?v={ASSET_V}\">\n</head>\n<body>\n"
                "<div class=\"device\">\n"
                f"{chrome}{''.join(sb)}{tabs}"
                "</div>\n</div>\n"
                f"{core}"
                f"<script>window.__APP_DEFAULT__ = {json.dumps(default)};</script>\n"
                "<script src=\"screens.js\"></script>\n"
                f"{page_script}"
                "</body>\n</html>\n")

    made = {}
    for t in nav["tabs"]:
        key, page = t["key"], t["page"]
        sids = t["screens"]
        if key == "login":
            src_login = SRC / "login.html"
            if src_login.exists():
                shutil.copyfile(src_login, OUT / "login.html")
            else:
                (OUT / "login.html").write_text(
                    "<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n<meta charset=\"utf-8\">\n"
                    "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\">\n"
                    "<title>登录 · LensCabin</title>\n<link rel=\"stylesheet\" href=\"app-split.css\">\n</head>\n"
                    "<body>\n<div class=\"device\">\n<div class=\"device-inner\">\n"
                    "<div class=\"screen on\" id=\"s-login\">\n"
                    "<div class=\"scroll\" style=\"padding:120px 24px\">\n"
                    "<h2>登录（骨架占位）</h2>\n"
                    "<p class=\"ts\">单 App 多角色：一个登录口，token 带角色。</p>\n"
                    "<p><a href=\"home.html#s-home\">→ 进工作台（演示）</a></p>\n"
                    "</div>\n</div>\n</div>\n</div>\n"
                    "<script src=\"screens.js\"></script>\n</body>\n</html>\n", encoding="utf-8")
            made["login.html"] = []
            continue
        if key == "c":
            for sid in sids:  # C 端：一屏一页，不带底栏/状态栏、不加载 app-core（顾客侧无登录态）
                # 顾客侧同样是设计稿：价格、库存、优惠全是写死的。文案换成顾客视角，
                # 不能说「第 4 批」这种内部术语，也不能让人去「电脑端后台」。
                blk = inject_static_banner(sid, blocks[sid], audience="c")
                (OUT / f"{sid}.html").write_text(
                    page_html(sid, [(sid, blk)], sid, False, None), encoding="utf-8")
                made[f"{sid}.html"] = [sid]
            continue
        default = MAIN_SCREEN[key]
        page_blocks = [(sid, blocks[sid]) for sid in sids]
        # 屏内结构补丁：把预览稿的演示件换成真实容器（SCREEN_PATCHES 见文件头说明）。
        # 补丁未命中就报错 —— 静默不替换会让演示数据上线，比报错危险得多。
        patched = []
        for sid, blk in page_blocks:
            for rx, rep, cnt in SCREEN_PATCHES.get(sid, []):
                new_blk, n = re.subn(rx, rep, blk, count=cnt, flags=re.S)
                if n != cnt:
                    sys.exit(f"FATAL: 屏 s-{sid} 的结构补丁未命中（期望 {cnt} 处，实际 {n} 处）：{rx[:60]}")
                blk = new_blk
            # s-all 目录：63 条副标题去掉预览稿的写死数字，计数改由前端按 DOM 算
            if sid == "all":
                blk = patch_all_dir(blk)
            # 折扣两条入口各自落到对应页签（data-mktt 是死属性，壳只认 data-tab）
            blk = patch_discount_entry(blk)
            # 未接真数据的屏：插横幅自己说明（名单见 STATIC_SCREEN_BATCH）
            blk = inject_static_banner(sid, blk)
            patched.append((sid, blk))
        page_blocks = patched
        # 额外脚本：home 页的会员两屏（s-members/s-member）单独成 page-members.js，
        # 避免 page-home.js 继续膨胀（它已管身份/待办/提现三块）
        page_js = EXTRA_SCRIPTS.get(page) or [f"page-{key}.js"]
        (OUT / page).write_text(page_html(t["label"], page_blocks, default, True, page_js),
                                encoding="utf-8")
        made[page] = sids

    # ---- split-src 公共资源整目录复制（app-core.js / app.css / page-*.js / login.html 等）----
    copied = []
    if SRC.exists():
        for f in sorted(SRC.iterdir()):
            if f.is_file():
                shutil.copyfile(f, OUT / f.name)
                copied.append(f.name)

    # ---- 对账：生成物 vs nav_map，双向 ----
    gen_ids = sorted(i for v in made.values() for i in v)
    nav_ids = sorted(nav_screens and [k[2:] for k in nav_screens])
    assert gen_ids == nav_ids, f"对账失败: gen={len(gen_ids)} nav={len(nav_ids)}"
    for fname, sids in made.items():
        if fname.endswith(".html") and fname != "login.html":
            for sid in sids:
                assert nav_screens["s-" + sid]["page"] in (fname, "c-*.html"), \
                    f"{sid} 归属 {nav_screens['s-' + sid]['page']} != {fname}"
    total = sum(len(v) for v in made.values())
    print(f"OK: {len(made)} 个物理页，{total} 屏对账通过（nav_map 64 屏无缺无重）")

    # ---- 静态屏名单完整性：名单里的 id 必须都真的存在 ----
    # 屏改名/删屏后，横幅会静默消失，而页面看着「正常」—— 必须让它变成生成失败。
    all_sids = {i for v in made.values() for i in v}
    ghost = sorted(k for k in STATIC_SCREEN_BATCH if k not in all_sids)
    if ghost:
        sys.exit(f"FATAL: STATIC_SCREEN_BATCH 里有 {len(ghost)} 个屏不存在：{ghost}"
                 f"（屏改名了就同步改名单，接完真数据了就删掉它）")
    print(f"OK: 静态屏横幅 {len(STATIC_SCREEN_BATCH)} 屏已标注（第 2 批 "
          f"{sum(1 for v in STATIC_SCREEN_BATCH.values() if v == 2)} / 第 3 批 "
          f"{sum(1 for v in STATIC_SCREEN_BATCH.values() if v == 3)} / 第 4 批 "
          f"{sum(1 for v in STATIC_SCREEN_BATCH.values() if v == 4)}）")

    # ---- 结构自检：div 平衡 / id 唯一 ----
    # 为什么放在生成器里：SCREEN_PATCHES 是正则替换，替换范围算错会吃掉或留下闭合标签，
    # 而浏览器会「自动补全」缺的 div —— 页面照样能开，只是结构悄悄错位（2026-11-09 商品屏
    # 就少了 gdPaneMain 的闭合，是靠外部校验脚本才发现的）。生成即校验，别等离线脚本。
    problems = []
    for f in sorted(OUT.glob("*.html")):
        html = f.read_text(encoding="utf-8")
        body = re.sub(r"<script[\s\S]*?</script>", "", html)
        body = re.sub(r"<style[\s\S]*?</style>", "", body)
        body = re.sub(r"<!--[\s\S]*?-->", "", body)
        opens, closes = len(re.findall(r"<div\b", body)), body.count("</div>")
        if opens != closes:
            problems.append(f"{f.name}: div {opens}/{closes}")
        ids = re.findall(r'\sid="([^"]+)"', body)
        dup = sorted({i for i in ids if ids.count(i) > 1})
        if dup:
            problems.append(f"{f.name}: 重复 id {dup}")
    if problems:
        sys.exit("FATAL: 结构自检失败 —— " + "; ".join(problems))
    print("结构自检通过：div 平衡、id 唯一")

    for fname in sorted(made):
        print(f"  {fname:<12} {len(made[fname]):>2} 屏  {made[fname]}")
    print(f"split-src 公共资源复制 {len(copied)} 个: {', '.join(copied)}")


if __name__ == "__main__":
    build()
