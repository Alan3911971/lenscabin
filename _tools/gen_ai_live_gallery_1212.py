# -*- coding: utf-8 -*-
"""生成「生产真实 DOM + 新旧 CSS」逐页对照画廊。

输入：_preview/_render_live/live-prod/<page>.png（线上 CSS 现状）
     _preview/_render_live/live-final/<page>.png（本地新层 + 根容器 class）
输出：_preview/AI独立壳页-线上对照_20261212.html
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
PROD = ROOT / "_preview/_render_live/live-prod"
FIX = ROOT / "_preview/_render_live/live-final"

TITLES = {
    "ai_automation": ("自动化任务", "左侧窄竖栏被拉成整屏大白板（单列化只命中一半规则），任务列表被挤到第二屏"),
    "ai_config": ("系统配置", "步骤条横排塌成「圈+文字」并排、文字挤到 44px 换行；标签页/步骤为旧紫 #7c3aed"),
    "ai_distribute": ("分发管理", "同上：窄栏单列化 + 旧紫"),
    "ai_geo-overview": ("GEO 总览", "同上：窄栏单列化"),
    "ai_geo-diagnose": ("GEO 诊断", "同上"),
    "ai_geo-inspect": ("GEO 检测", "同上"),
    "ai_geo-knowledge": ("GEO 知识库", "同上"),
    "ai_geo-leads": ("GEO 线索", "同上"),
    "ai_geo-questions": ("GEO 问题库", "同上"),
    "ai_geo-sources": ("GEO 信源", "同上"),
    "ai_launch": ("投放管理", "同上"),
    "ai_member": ("成员管理", "同上"),
    "ai_monitor": ("监测中心", "同上"),
}


def main():
    cards = []
    for stem, (title, note) in TITLES.items():
        a = PROD / (stem + ".png")
        b = FIX / (stem + ".png")
        if not (a.exists() and b.exists()):
            continue
        cards.append(f"""
  <section class="card">
    <header><h2>{title}</h2><p>{note}</p></header>
    <div class="pair">
      <figure><figcaption>线上现状（生产 CSS）</figcaption><img loading="lazy" src="{a.relative_to(ROOT / '_preview').as_posix()}"></figure>
      <figure><figcaption>修复后（本地新层 + 根容器补类）</figcaption><img loading="lazy" src="{b.relative_to(ROOT / '_preview').as_posix()}"></figure>
    </div>
  </section>""")

    html = """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8"><title>AI 独立壳页 · 线上真实现状 vs 修复（2026-12-12）</title>
<style>
:root{--bg:#EDF2F1;--card:#fff;--line:#DFEAE7;--ink:#0F1728;--ink2:#527168;--brand:#0E7A6B}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font:14px/1.6 "Microsoft YaHei","PingFang SC",-apple-system,sans-serif}
.wrap{max-width:1500px;margin:0 auto;padding:26px 22px 60px}
h1{font-size:22px;margin:0 0 6px}
.sub{color:var(--ink2);margin:0 0 8px;font-size:13px}
.note{background:#fff;border:1px solid var(--line);border-left:3px solid var(--brand);border-radius:8px;padding:10px 14px;margin:0 0 20px;font-size:12.5px;color:var(--ink2)}
.card{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:16px 16px 18px;margin-bottom:16px}
.card h2{font-size:15px;margin:0 0 4px}
.card p{margin:0 0 12px;color:var(--ink2);font-size:12px}
.pair{display:grid;grid-template-columns:1fr 1fr;gap:12px}
figure{margin:0;border:1px solid var(--line);border-radius:10px;overflow:hidden;background:#F7FAF9}
figcaption{font-size:12px;padding:6px 10px;color:var(--ink2);border-bottom:1px solid var(--line);background:#fff}
img{display:block;width:100%}
</style></head><body><div class="wrap">
<h1>AI 独立壳页 · 线上真实现状 vs 修复</h1>
<p class="sub">2026-12-12 · 13 页 · 左右两侧是**同一份生产 DOM**（curl 带会话抓取），只替换 CSS 来源</p>
<p class="note">左边是现在线上用户看到的画面，右边是本地新样式层 + 模板给根容器补 <code>.merchant-content.og-root</code> 之后的效果。
两侧 DOM 完全相同，差异只可能来自 CSS / 类名，可逐页归因。</p>
""" + "".join(cards) + """
</div></body></html>"""
    out = ROOT / "_preview/AI独立壳页-线上对照_20261212.html"
    out.write_text(html, encoding="utf-8")
    print("written", out, "cards", len(cards))


if __name__ == "__main__":
    main()
