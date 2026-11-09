# -*- coding: utf-8 -*-
"""把 _app_full_preview.html 的 64 屏拆成 7 个物理页 + 共享 screens.js + app-split.css。

真源：_app_v2/_nav_map.json（屏 -> 物理页归属，由 gen_nav_map.py 生成并 64/64 对账）。
输出：_app_v2/split/（构建产物目录，后续合入 storeapp 时再迁，不直接覆盖生产镜像页）。

规则：
  - login 页 nav_map 无屏，从 _app_v2/split-src/login.html 移植生产版（增量改造，不重写）。
  - c tab 的 4 屏每屏一页（cact/cgroup/corder/cpaid.html，C 端承接不带底栏与状态栏、不加载 app-core）。
  - 其余 5 页（home/goods/ai/orders/biz）带状态栏 + 底栏，页内 show() 显隐 + #s-xxx 深链，
    加载 app-core.js（生产版公共 JS 全量复制在 split-src/）+ 各页接线脚本 page-<key>.js。
  - 手写源都在 _app_v2/split-src/（版本管理），split/ 永远整体重建 —— 改接线改 split-src 再重跑，
    直接改 split/ 会在下次重跑时被冲掉。
  - 每页默认屏 = 底栏主屏（ai 页默认 aipick）；默认屏带 class "on"。
  - 跨页跳转优先走 AppGo（自动加 ?v= 时间戳，避开 WebView 缓存停在旧版的坑）；无 AppGo 时退回 location.href。
  - 预览稿的演示脚本（8600 行）不带过来：骨架只做导航壳，屏内交互随"逐屏接真数据"迁移。

用法：python _tools/split_app_pages.py   （重跑幂等，输出目录整体重建）
"""
import json
import re
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PREVIEW = ROOT / "_app_full_preview.html"
NAV = ROOT / "_app_v2" / "_nav_map.json"
SRC = ROOT / "_app_v2" / "split-src"
OUT = ROOT / "_app_v2" / "split"

MAIN_SCREEN = {"home": "home", "goods": "goods", "ai": "aipick",
               "orders": "orders", "biz": "biz"}  # 页 -> 默认屏
TABBAR_GO = {"ai": "aipick"}  # tab key -> 底栏按钮 data-go（其余同名）
EXTRA_ATTRS = ["data-seg", "data-ertab", "data-mktt", "data-zt",
               "data-sft", "data-syt", "data-bnat", "data-tab",
               # 会员上下文：从会员列表/详情点「开单」要把 mid/姓名带到开单屏，
               # 否则开单页只有空壳，店员得重新搜人（等于白点一次）
               "data-mid", "data-cust",
               # AI 屏：选 Agent 页输入的那句话要带进会话直接发（page-ai.js 用隐藏
               # data-go="chat" 按钮走本壳的点击委托，避免自己改 hash 不激活屏）
               "data-msg"]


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
    # 会员两屏 + 开单屏：三个模块各自成文件，不让工作台脚本继续膨胀
    "home.html": ["page-home.js", "page-members.js", "page-order.js"],
    # AI 开单要出付款码：qrcode.min.js 用仓库里的本地副本（mod-admin 那份），
    # 不引 CDN —— 门店断外网时 CDN 拉不到，付款码就白屏了
    "ai.html": ["qrcode.min.js", "page-ai.js"],
}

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


def build():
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
        core = ('<script src="app-core.js?v=20261109a"></script>\n'
                if with_chrome else "")
        # page_js 可为单个文件名或列表（home 页除 page-home.js 外还挂 page-members.js）
        scripts = page_js if isinstance(page_js, (list, tuple)) else ([page_js] if page_js else [])
        page_script = "".join(
            f'<script src="{s}?v=20261109a"></script>\n' for s in scripts)
        return ("<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n"
                "<meta charset=\"utf-8\">\n"
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\">\n"
                f"<title>{title} · LensCabin</title>\n"
                "<link rel=\"stylesheet\" href=\"app-split.css\">\n</head>\n<body>\n"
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
                (OUT / f"{sid}.html").write_text(
                    page_html(sid, [(sid, blocks[sid])], sid, False, None), encoding="utf-8")
                made[f"{sid}.html"] = [sid]
            continue
        default = MAIN_SCREEN[key]
        page_blocks = [(sid, blocks[sid]) for sid in sids]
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
    for fname in sorted(made):
        print(f"  {fname:<12} {len(made[fname]):>2} 屏  {made[fname]}")
    print(f"split-src 公共资源复制 {len(copied)} 个: {', '.join(copied)}")


if __name__ == "__main__":
    build()
