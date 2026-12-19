# -*- coding: utf-8 -*-
"""生成「AI 独立壳页 · 15 页」线上现状 vs 最终样式 对照画廊。

数据来源（两侧 DOM 完全一致，差异只来自 CSS 与根容器 class）：
  线上现状：_preview/_render_live/live-prod/      (13 页)
            _preview/_render_live/pipe-prod/      (pipeline)
            _preview/_render_live/gap-prod/       (brand onboarding)
  最终样式：_preview/_render_live/live-ship/       (15 页，同一份 DOM + 本地 CSS 层 + 补 class)
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
SHIP = ROOT / "_preview/_render_live/live-ship"

# (stem, 标题, 线上现状一句话, 线上图目录)
PAGES = [
    ("ai_automation", "自动化任务", "窄竖栏被拉成整屏大白板：栅格改单列全局命中，改横条只认 .merchant-content，本页没这个类 → 任务列表被推到第二屏", "live-prod"),
    ("ai_config", "系统配置", "窄栏单列化 + 步骤条「圈与文字并排」文字挤成 44px 换行 + 旧紫 #7c3aed", "live-prod"),
    ("ai_distribute", "分发管理", "窄栏单列化 + 旧紫组件", "live-prod"),
    ("ai_geo-overview", "GEO 总览", "导航是纯内联 div、连 .sidebar 类都没有，栅格被全局改单列 → 9 个入口各占整行", "live-prod"),
    ("ai_geo-diagnose", "GEO 诊断", "同上", "live-prod"),
    ("ai_geo-inspect", "GEO 检测", "同上", "live-prod"),
    ("ai_geo-knowledge", "GEO 知识库", "同上", "live-prod"),
    ("ai_geo-leads", "GEO 线索", "同上", "live-prod"),
    ("ai_geo-questions", "GEO 问题库", "同上", "live-prod"),
    ("ai_geo-sources", "GEO 信源", "同上", "live-prod"),
    ("ai_launch", "投放管理", "窄栏单列化 + 旧紫", "live-prod"),
    ("ai_member", "成员管理", "导航区吃掉 300px 高，成员表格被推到 736px 以下", "live-prod"),
    ("ai_monitor", "监测中心", "窄栏单列化 + 旧紫", "live-prod"),
    ("ai_brand_onboarding", "品牌初始化", "旧 .layout 壳没被任何 V2 规则覆盖：步骤圈仍是旧紫 rgb(124,58,237)", "gap-prod"),
    ("ai_pipeline", "创作流水线（看板）", "6 列栅格 '80px 180px 200px 240px 240px 1fr' 被防白板规则整条覆盖成单列 → 六列塌成纵向堆叠，整页 3000px 高、右侧全空", "pipe-prod"),
]

HEAD = """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8"><title>AI 独立壳页 · 线上对照（15 页）</title>
<style>
:root{--bg:#EDF2F1;--card:#fff;--line:#DFEAE7;--ink:#0F1728;--ink2:#527168;--brand:#0E7A6B}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font:14px/1.6 "Microsoft YaHei","PingFang SC",-apple-system,sans-serif}
.wrap{max-width:1400px;margin:0 auto;padding:28px 22px 70px}
h1{font-size:22px;margin:0 0 6px}
.sub{color:var(--ink2);margin:0 0 8px}
.meta{background:#fff;border:1px solid var(--line);border-radius:10px;padding:12px 16px;margin:0 0 22px;font-size:12.5px;color:var(--ink2);line-height:1.9}
.meta b{color:var(--ink)}
.card{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:16px 18px 20px;margin-bottom:18px}
.card h2{font-size:15px;margin:0 0 4px}
.card p{margin:0 0 12px;color:var(--ink2);font-size:12px}
.pair{display:grid;grid-template-columns:1fr 1fr;gap:14px}
figure{margin:0;border:1px solid var(--line);border-radius:10px;overflow:hidden;background:#F7FAF9}
figcaption{font-size:12px;padding:7px 10px;color:var(--ink2);border-bottom:1px solid var(--line);background:#fff;display:flex;justify-content:space-between}
figcaption .a{color:#B4472F}
figcaption .b{color:var(--brand);font-weight:600}
img{display:block;width:100%}
</style></head>
<body><div class="wrap">
<h1>AI 独立壳页 · 线上对照（15 页）</h1>
<p class="sub">左＝线上现在（生产 CSS）｜右＝本次修复后（同一份生产 DOM，只换成本地 CSS 层 + 补根容器 class）</p>
<div class="meta">
  <b>为什么可以归因：</b>左右两侧的 HTML 是同一份——带生产会话 curl 下来的真实页面，未做任何内容改动；
  右侧只多了一条 class（<code>merchant-content og-root</code>，已在模板源码里）并换成本地样式层。
  所以每一处差异只可能来自 CSS 或那条 class，排除"环境不同/数据不同"的干扰。<br>
  <b>未纳入：</b><code>ai/chat</code>（需 agentId 参数，要线上会话验）、<code>ai/geo-frag</code>（公共片段，不是页面）、<code>ai/brand/probe</code>（860 字节占位页，路由 302）。
</div>
"""


def main():
    cards = []
    missing = []
    for stem, title, note, prod_dir in PAGES:
        a = ROOT / "_preview/_render_live" / prod_dir / (stem + ".png")
        b = SHIP / (stem + ".png")
        if not (a.exists() and b.exists()):
            missing.append(stem)
            continue
        # 相对路径必须相对「HTML 所在目录」算，不是相对项目根：
        # 预览服务把 _preview/ 映射成静态根，写成 _preview/xxx 会 403（全图空白）。
        ra = a.relative_to(ROOT / "_preview").as_posix()
        rb = b.relative_to(ROOT / "_preview").as_posix()
        cards.append(f"""
  <section class="card">
    <header><h2>{title}</h2><p>{note}</p></header>
    <div class="pair">
      <figure><figcaption><span>线上现状</span><span class="a">before</span></figcaption><img src="{ra}" loading="lazy"></figure>
      <figure><figcaption><span>修复后</span><span class="b">after</span></figcaption><img src="{rb}" loading="lazy"></figure>
    </div>
  </section>""")
    out = ROOT / "_preview/AI独立壳页-线上对照-15页_20261212.html"
    out.write_text(HEAD + "".join(cards) + "\n</div></body></html>", encoding="utf-8")
    print("written", out, "cards=", len(cards), "missing=", missing)


if __name__ == "__main__":
    main()
