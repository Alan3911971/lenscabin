#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
把生产真实渲染的旧 orders 页面，重排成 pv2 新结构，生成可截图的静态 demo。
用途：不部署也能看到新版式的真实观感（真实数据 + 真实样式栈）。
"""
import re, os, sys

SRC = 'D:/devtools/_tmp/orders_live.html'
CSS = 'D:/workspace-java/lenscabin-platform/mod-merchant/src/main/resources/static/merchant/layout-v2.css'
OUT = 'D:/workspace-java/lenscabin-platform/_preview_orders_v2.html'

s = open(SRC, encoding='utf-8').read()

# ---- 1. 抽出真实片段 ----
def grab(pattern, flags=re.S):
    m = re.search(pattern, s, flags)
    return m.group(0) if m else ''

sidebar = ''
_bi = s.find('<body')
_mi = s.find('<div class="merchant-main">')
if _bi >= 0 and _mi > _bi:
    sidebar = s[_bi + len('<body>'):_mi].strip()

header = grab(r'<div class="admin-header">.*?</div>\s*</div>')

table = grab(r'<table class="table table-hover admin-table mb-0 order-table">.*?</table>')

pager = grab(r'<div class="d-flex justify-content-end align-items-center mt-3 p-2 bg-light rounded"[^>]*>.*?</nav>\s*</div>')
pager = pager or grab(r'<div class="d-flex justify-content-end align-items-center mt-3 p-2 bg-light rounded".*?</div>\s*</div>\s*</div>')

# KPI 数值（真实）
def kpi(label):
    mm = re.search(r'>' + re.escape(label) + r'</div>\s*<div class="[^"]*"[^>]*>([^<]*)</div>', s)
    return mm.group(1).strip() if mm else '0'

vals = {k: kpi(k) for k in ['今日订单','今日销售额','本周订单','本周销售额','本月订单','本月销售额']}
total_match = re.search(r'共\s*<strong>(\d+)</strong>\s*条记录', s)
total = total_match.group(1) if total_match else '0'

css = open(CSS, encoding='utf-8').read()

stat_labels = [
    ('今日订单', vals['今日订单'], ''),
    ('今日销售额', vals['今日销售额'], 'is-accent'),
    ('本周订单', vals['本周订单'], ''),
    ('本周销售额', vals['本周销售额'], 'is-accent'),
    ('本月订单', vals['本月订单'], ''),
    ('本月销售额', vals['本月销售额'], 'is-accent'),
]
stats_html = '\n'.join(
    f'''      <div class="pv2-stat">
        <span class="pv2-stat-lbl">{lb}</span>
        <span class="pv2-stat-val {cls}">{v}</span>
      </div>''' for lb, v, cls in stat_labels)

# 筛选表单：从真实页抓两个 form（原样保留）
forms = re.findall(r'<form class="row g-2 align-items-end[^"]*"[^>]*>.*?</form>', s, re.S)
forms_html = '\n        <div class="pv2-form-sep"></div>\n'.join(forms)

html = f'''<!DOCTYPE html>
<html lang="zh-CN" data-theme="light">
<head>
<meta charset="utf-8">
<base href="https://lenscabin.com/">
<title>订单管理 · pv2 预览</title>
<link rel="stylesheet" href="/static/merchant/vendor/bootstrap/bootstrap.min.css">
<link rel="stylesheet" href="/static/merchant/vendor/fontawesome/css/all.min.css">
<link rel="stylesheet" href="/static/merchant/merchant.css">
<link rel="stylesheet" href="/static/merchant/theme.css">
<style>{css}</style>
</head>
<body>
{sidebar}
<div class="merchant-main">
  {header}
  <div class="merchant-content pv2">

    <div class="pv2-head">
      <div class="pv2-head-titles">
        <h1 class="pv2-title">
          订单管理
          <span class="pv2-count">共 {total} 条</span>
        </h1>
        <p class="pv2-sub">今日 <b>{vals['今日订单']}</b> 单 · 本周 <b>{vals['本周订单']}</b> 单 · 本月 <b>{vals['本月订单']}</b> 单，本月销售额 <b>{vals['本月销售额']}</b></p>
      </div>
      <div class="pv2-head-actions">
        <a href="#" class="btn btn-primary btn-sm"><i class="fas fa-plus me-1"></i>新增订单</a>
        <a href="#" class="btn btn-outline-secondary btn-sm"><i class="fas fa-download me-1"></i>导出 Excel</a>
        <button type="button" class="btn btn-outline-danger btn-sm"><i class="fas fa-times-circle me-1"></i>批量关闭</button>
      </div>
    </div>

    <div class="pv2-stats">
{stats_html}
    </div>

    <div class="pv2-panel pv2-filters">
      <div class="pv2-panel-hd">
        <span class="pv2-panel-title"><i class="fas fa-filter"></i>筛选条件</span>
        <div class="pv2-panel-actions">
          <a href="#" class="btn btn-outline-secondary btn-sm"><i class="fas fa-undo me-1"></i>重置全部</a>
        </div>
      </div>
      <div class="pv2-panel-bd">
        {forms_html}
      </div>
    </div>

    <div class="pv2-panel">
      <div class="pv2-panel-hd">
        <span class="pv2-panel-title"><i class="fas fa-list"></i>订单列表</span>
        <div class="pv2-panel-actions">
          <span class="pv2-panel-meta">共 {total} 条</span>
        </div>
      </div>
      <div class="pv2-panel-bd is-flush">
        <div class="table-responsive">
          {table}
        </div>
      </div>
    </div>
  </div>
</div>
</body>
</html>'''

open(OUT, 'w', encoding='utf-8').write(html)
print('written', OUT, len(html), 'bytes')
print('sidebar', len(sidebar), 'header', len(header), 'table', len(table), 'forms', len(forms))
