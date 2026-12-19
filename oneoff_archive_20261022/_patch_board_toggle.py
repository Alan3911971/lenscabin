# -*- coding: utf-8 -*-
"""把「演示/真实数据切换层」写进正式模板 merchant-board-fullscreen.html。

铁律 2：只在 </body> 前追加（幂等：已存在 START/END 哨兵时整体替换），
原版 DOM / 样式 / 脚本一行不改。

真实数据不再写死快照，改为 fetch('/merchant/api/board/stats') 取后端实时值；
取数失败会明确告警并回退演示数据（防止把演示数据误当真数据）。
真实模式下（2026-10-11 用户定版）：
  · 有真实数据的区块（KPI / 排行 / 表格 / 图表）→ 填真实值
  · 暂时没有真实数据来源的模块 → **原样保留原版演示数据**（用户明确要求，不做遮罩、不置「—」）
    并在切换按钮角标上显示回落项数量「真实数据 · N 项为示例」，保证知情不误判
  · 趋势图的「今日/近7日/近30日」切换被锁（真实口径固定近 14 天），避免点回假数据
"""
import io
import os

SRCS = [
    os.path.join('mod-merchant', 'src', 'main', 'resources', 'templates',
                 'merchant', 'merchant-board-fullscreen.html'),       # 商家全厂大屏
    os.path.join('mod-merchant', 'src', 'main', 'resources', 'templates',
                 'merchant', 'store-board-fullscreen.html'),          # 单门店大屏
]
START = '<!-- BOARD_TOGGLE_START -->'
END = '<!-- BOARD_TOGGLE_END -->'

BLOCK = START + r"""
<!-- ============================================================
     演示 / 真实 数据切换层（2026-10-11 新增，原版 DOM 与脚本未改动）
     演示模式 = 原版渲染结果（写死的示例数据，仅用于给客户演示）
     真实模式 = 后端 /merchant/api/board/stats 实时取数
     维度 = 单门店大屏(/merchant/stores/{id}/fullscreen)自动只取该门店；商家大屏取全厂汇总
     无真实数据来源的模块 = 原样保留原版演示数据（用户定版 2026-10-11）
        · 并在切换按钮角标显示回落数量「真实数据 · N 项为示例」，保证知情、不误判
     取数失败 = 角标红字告警 + 打开演示水印（防止把演示数据误当真数据）
     ============================================================ -->
<style>
#boardModeBox{position:fixed;right:20px;bottom:20px;z-index:99999;display:flex;align-items:center;gap:10px;
  background:rgba(13,24,41,.92);border:1px solid #1e3a5f;border-radius:22px;padding:8px 14px;
  box-shadow:0 6px 24px rgba(0,0,0,.45);font-family:system-ui,"Microsoft YaHei",sans-serif}
#boardModeFlag{font-size:12px;font-weight:600;padding:3px 10px;border-radius:11px}
#boardModeFlag.real{background:#052e16;color:#4ade80;border:1px solid #166534}
#boardModeFlag.demo{background:#450a0a;color:#f87171;border:1px solid #7f1d1d}
#boardModeBtn{font-size:12px;cursor:pointer;background:#1e40af;color:#fff;border:none;
  border-radius:14px;padding:6px 14px;font-family:inherit}
#boardModeBtn:hover{background:#1d4ed8}
#boardDemoWatermark{position:fixed;left:0;right:0;top:0;bottom:0;z-index:99990;pointer-events:none;
  display:none;align-items:center;justify-content:center}
#boardDemoWatermark.on{display:flex}
#boardDemoWatermark span{font-size:120px;font-weight:800;color:rgba(248,113,113,.10);
  transform:rotate(-24deg);letter-spacing:14px;font-family:system-ui,"Microsoft YaHei",sans-serif}
.nodata-mask{position:absolute;inset:0;background:rgba(9,9,11,.86);display:flex;align-items:center;
  justify-content:center;color:#a1a1aa;font-size:12px;border-radius:4px;z-index:5;
  font-family:system-ui,"Microsoft YaHei",sans-serif;letter-spacing:1px;text-align:center;padding:6px}
.panel-nodata{background:rgba(9,9,11,.94)}
.rank-empty{padding:18px 10px;text-align:center;color:#71717a;font-size:12px;
  font-family:system-ui,"Microsoft YaHei",sans-serif}
</style>

<div id="boardModeBox">
  <span id="boardModeFlag" class="real">真实数据</span>
  <button id="boardModeBtn">切到演示数据</button>
</div>
<div id="boardDemoWatermark"><span>演示数据</span></div>

<script>
(function () {
  var API = '/merchant/api/board/stats';
  var KEY = 'lenscabinBoardMode';
  var mode = 'real';
  try { mode = localStorage.getItem(KEY) || 'real'; } catch (e) {}
  /* 单门店大屏：/merchant/stores/{id}/fullscreen → 只看该门店 */
  var sm = location.pathname.match(/\/stores\/(\d+)\/fullscreen/);
  var STORE_ID = sm ? sm[1] : null;
  var apiUrl = API + (STORE_ID ? ('?storeId=' + STORE_ID) : '');
  /* 回落计数：真实模式下「没有真实数据来源」的模块数量（这些模块沿用原版演示数据） */
  var FB = 0;
  function fb() { FB++; }

  function noDataLi() { return '<li class="rank-empty">暂无数据（生产库无记录）</li>'; }

  var EMPTY_TEXT = {
    stockAlert: '无低于安全库存的商品',
    stockAlertDetail: '无低于安全库存的商品',
    guideRank: '暂无数据（无导购业绩记录）',
    contentRank: '暂无数据（无分发记录）'
  };
  function renderRankEl(el, d, id) {
    if (!d || !d.length) {
      /* 用户定版：没有真实数据来源 → 原样保留原版演示数据（不清空、不遮罩） */
      fb();
      el.title = '该模块暂无真实数据来源，当前显示的是原版演示数据';
      return;
    }
    el.innerHTML = d.map(function (x, i) {
      return '<li class="rank-item"><span class="rank-num">' + (i + 1) + '</span>'
        + '<span class="rank-name">' + x.name + '</span>'
        + '<span class="rank-val">' + x.val + '</span>'
        + '<div class="rank-bar"><div class="rank-bar-fill" style="width:' + x.pct + '%"></div></div></li>';
    }).join('');
  }

  /* 用真实数据覆盖 echarts：饼图换 items，柱/折图用 items 或 x+series（保持原样式与图表类型） */
  function setChart(id, cfg) {
    var el = document.getElementById(id);
    if (!el || typeof echarts === 'undefined') return false;
    if (el.getAttribute('data-nodata') === '1') return 'masked';   // 已判定无真实数据，不再动它
    var ins = null;
    try { ins = echarts.getInstanceByDom(el); } catch (e) {}
    if (!ins) return false;
    try {
      var op = ins.getOption();
      var s0 = op.series && op.series[0];
      var items = (cfg.items && cfg.items.length) ? cfg.items : null;
      var nSer = (op.series || []).length;
      var patch = {};
      var expect = 0;
      /* 原图若用 dataset 供数，必须先清掉，否则 setOption 会被 dataset 覆盖成原示例数据 */
      if (op.dataset && op.dataset.length) patch.dataset = [{source: []}];
      /* 横向条形图的类目在 yAxis 上 */
      var cateOnY = !!(op.yAxis && op.yAxis[0] && op.yAxis[0].type === 'category');
      if (items && s0 && s0.type === 'pie') {
        patch.series = [{data: items}];
        for (var k = 1; k < nSer; k++) patch.series.push({data: []});
        expect = items.length;
      } else if (items) {
        var names = items.map(function (x) { return x.name; });
        var vals = items.map(function (x) { return x.value; });
        if (cateOnY) patch.yAxis = [{data: names}];
        else if (op.xAxis && op.xAxis.length) patch.xAxis = [{data: names}];   // 漏斗等无轴图不设轴
        var out1 = [];
        for (var i = 0; i < nSer; i++) out1.push(i === 0 ? {data: vals} : {data: []});
        patch.series = out1;
        expect = items.length;
      } else if (cfg.x || cfg.series) {
        if (!cateOnY && op.xAxis && op.xAxis.length && cfg.x) patch.xAxis = [{data: cfg.x}];
        if (cateOnY && op.yAxis && op.yAxis.length && cfg.x) patch.yAxis = [{data: cfg.x}];
        if (nSer && cfg.series) {
          var out2 = [];
          for (var j = 0; j < nSer; j++) out2.push(cfg.series[j] ? {data: cfg.series[j]} : {data: []});
          patch.series = out2;
        }
        expect = cfg.series && cfg.series[0] ? cfg.series[0].length : 0;
      } else {
        return 'empty';
      }
      ins.setOption(patch);
      /* 回读校验：没真正换掉就报 stale（宁可标「暂无数据」，也不能留示例数字） */
      try {
        var chk = ins.getOption();
        var got = chk.series && chk.series[0] && chk.series[0].data;
        if (expect > 0 && (!got || got.length !== expect)) return 'stale';
      } catch (e2) { return 'stale'; }
      return true;
    } catch (e) { return false; }
  }

  function maskChart(id) {
    var el = document.getElementById(id);
    if (!el) return;
    el.setAttribute('data-nodata', '1');
    if (el.querySelector('.nodata-mask')) return;
    el.style.position = 'relative';
    var m = document.createElement('div');
    m.className = 'nodata-mask';
    m.textContent = '暂无记录（当前 0 条）';
    m.title = '该模块已接入真实数据源，业务数据产生后会自动显示';
    el.appendChild(m);
  }

  /* 表格：按表头文字语义匹配真实字段，列数对齐（不认识的列留 —） */
  var STATUS_RE = /^(PAID|PENDING|COMPLETED|CANCELLED|REFUNDED|RETURN_SHIPPED|SUBMITTED|APPROVED|PUBLISHED|FAILED|PROCESSING|正常|低库存|已结算|待结算|已支付|待支付)$/;
  function cellFor(row, th) {
    var t = (th || '').replace(/\s/g, '');
    function has(k) { return row[k] !== undefined && row[k] !== null && row[k] !== ''; }
    if (/时间|日期/.test(t) && has('time')) return row.time;
    if (/状态/.test(t) && has('status')) return row.status;
    if (/订单号|单号|编号/.test(t) && has('no')) return row.no;
    if (/门店/.test(t) && has('store')) return row.store;
    if (/平台/.test(t) && has('platform')) return row.platform;
    if (/渠道|来源/.test(t) && has('source')) return row.source;
    if (/导购|员工|客服|姓名/.test(t) && has('staff')) return row.staff;
    if (/类型|品类/.test(t) && has('type')) return row.type;
    if (/客单价/.test(t) && has('avgPrice')) return row.avgPrice;
    if (/佣金/.test(t) && has('commission')) return row.commission;
    if (/净额|净收入/.test(t) && has('net')) return row.net;
    if (/安全/.test(t) && has('safety')) return row.safety;
    if (/库存/.test(t) && has('stock')) return row.stock;
    if (/详情|内容|备注|说明/.test(t) && has('detail')) return row.detail;
    if (/供应商|厂家/.test(t) && has('supplier')) return row.supplier;
    if (/品牌/.test(t) && has('brand')) return row.brand;
    if (/数量|笔数|单量|订单数/.test(t) && has('cnt')) return row.cnt;
    if (/金额|销售额|营收|总额|业绩|价格/.test(t) && has('amount')) return row.amount;
    if (/标题|名称|商品|结算/.test(t) && has('name')) return row.name;
    if (has('name')) return row.name;
    if (has('no')) return row.no;
    return '—';
  }
  function renderTable(id, rows) {
    var el = document.getElementById(id);
    if (!el) return 'none';
    var table = el.closest ? el.closest('table') : null;
    var ths = table ? Array.prototype.map.call(table.querySelectorAll('thead th'),
      function (x) { return x.innerText.trim(); }) : [];
    var n = ths.length || 5;
    if (!rows || !rows.length) {
      /* 用户定版：没有真实数据来源 → 原样保留原版演示数据行（不清空、不遮罩） */
      fb();
      el.title = '该表暂无真实数据来源，当前显示的是原版演示数据';
      return 'empty';
    }
    el.innerHTML = rows.map(function (row) {
      var tds = [];
      for (var i = 0; i < n; i++) {
        var v = cellFor(row, ths[i]);
        if (STATUS_RE.test(v)) {
          var cls = /(FAILED|REFUNDED|低库存|待结算)/.test(v) ? 'tag-red'
            : /(PUBLISHED|COMPLETED|正常|PAID|已结算)/.test(v) ? 'tag-green' : 'tag-gold';
          tds.push('<td><span class="tag ' + cls + '">' + v + '</span></td>');
        } else {
          tds.push('<td>' + v + '</td>');
        }
      }
      return '<tr>' + tds.join('') + '</tr>';
    }).join('');
    return 'ok';
  }

  function applyReal(D) {
    FB = 0;   /* 每轮重新统计（echarts 异步初始化会重试多轮） */
    /* KPI 卡：有真实值的填真值；没有真实值的保留原版演示数据（用户定版） */
    Array.prototype.forEach.call(document.querySelectorAll('.kpi-card'), function (card) {
      var lab = card.querySelector('.kpi-label');
      if (!lab) return;
      var rv = D.kpi && D.kpi[lab.textContent.trim()];
      var val = card.querySelector('.kpi-value');
      var sub = card.querySelector('.kpi-sub');
      if (!rv) {
        fb();
        card.title = '该指标暂无真实数据来源，当前显示的是原版演示数据';
        return;
      }
      if (val) {
        var u = val.querySelector('.unit');
        val.innerHTML = rv[0] + (u ? u.outerHTML : '');
      }
      if (sub) sub.innerHTML = rv[1];
    });
    /* 排行 */
    if (D.ranks) {
      Object.keys(D.ranks).forEach(function (id) {
        var el = document.getElementById(id);
        if (el) renderRankEl(el, D.ranks[id], id);
      });
    }
    /* 面板右上角的状态标签也要跟着真实值走（否则出现「12款低库存」配「无低库存商品」的矛盾） */
    Array.prototype.forEach.call(document.querySelectorAll('.panel-head'), function (h) {
      var title = h.querySelector('.panel-title');
      var tag = h.querySelector('.tag');
      if (!title || !tag) return;
      var t = title.innerText.trim();
      if (t.indexOf('库存预警') === 0) {
        var n = (D.ranks && D.ranks.stockAlert) ? D.ranks.stockAlert.length : 0;
        if (n > 0) {          /* 无真实低库存数据时保留原版标签，避免出现「无低库存」配演示列表的矛盾 */
          tag.textContent = n + ' 款低于安全库存';
          tag.className = 'tag tag-red';
        }
      } else if (t.indexOf('退款监控') === 0 && D.kpi && D.kpi['退款率']) {
        tag.textContent = '退款率 ' + D.kpi['退款率'][0];
      }
    });
    /* 表格 */
    if (D.tables) {
      Object.keys(D.tables).forEach(function (id) { renderTable(id, D.tables[id]); });
    }
    /* 图表（echarts 异步初始化，取不到实例就下一轮重试） */
    var pending = [];
    if (D.charts) {
      Object.keys(D.charts).forEach(function (id) {
        var ok = setChart(id, D.charts[id]);
        if (ok === false) pending.push(id);                 // 实例还没起来 → 下一轮再试
        else if (ok === 'empty' || ok === 'stale') {
          /* 无真实数据 / 替换失败 → 保留原版演示图形（用户定版），只记数 */
          fb();
          var ce = document.getElementById(id);
          if (ce) ce.title = '该图暂无真实数据来源，当前显示的是原版演示数据';
        }
      });
    }
    /* 页面上存在、但后端确实没有数据来源的图表 → 原样保留原版演示数据（用户定版） */
    Array.prototype.forEach.call(document.querySelectorAll('[id^="chart"]'), function (el) {
      if (!D.charts || !D.charts[el.id]) {
        fb();
        el.title = '该图暂无真实数据来源，当前显示的是原版演示数据';
      }
    });
    return pending;
  }

  function setFlag(cls, text) {
    var f = document.getElementById('boardModeFlag');
    if (f) { f.className = cls; f.textContent = text; }
  }
  function setWatermark(on) {
    var wm = document.getElementById('boardDemoWatermark');
    if (wm) wm.className = on ? 'on' : '';
  }
  function flash(msg) {
    var f = document.getElementById('boardModeFlag');
    if (!f) return;
    var oldT = f.textContent, oldC = f.className;
    f.className = 'demo'; f.textContent = msg;
    setTimeout(function () { f.textContent = oldT; f.className = oldC; }, 1800);
  }
  function lockTrendSeg() {
    var seg = document.getElementById('trendSeg');
    if (!seg || seg.getAttribute('data-locked')) return;
    seg.setAttribute('data-locked', '1');
    seg.style.opacity = '.45';
    seg.title = '真实数据口径固定为近 14 天';
    seg.addEventListener('click', function (e) {
      e.preventDefault();
      e.stopImmediatePropagation();
      flash('真实数据固定「近 14 天」');
    }, true);
  }
  /* 真实模式角标：有回落模块时明示「部分为示例」，避免把演示数字当真数据（悬停看明细） */
  function flagReal() {
    var f = document.getElementById('boardModeFlag');
    if (!f) return;
    f.className = 'real';
    if (FB > 0) {
      f.textContent = '真实数据（部分为示例）';
      f.title = '本页 ' + FB + ' 个模块暂无真实数据来源，沿用原版演示数据；其余均为后端实时数据';
    } else {
      f.textContent = '真实数据';
      f.title = '全部模块均为后端实时数据';
    }
  }
  function syncUI() {
    var btn = document.getElementById('boardModeBtn');
    if (btn) btn.textContent = (mode === 'real') ? '切到演示数据' : '切回真实数据';
    if (mode === 'demo') { setFlag('demo', '演示数据（非真实）'); setWatermark(true); }
    else { flagReal(); setWatermark(false); }
  }

  var btnEl = document.getElementById('boardModeBtn');
  if (btnEl) {
    btnEl.addEventListener('click', function () {
      mode = (mode === 'real') ? 'demo' : 'real';
      try { localStorage.setItem(KEY, mode); } catch (e) {}
      location.reload();
    });
  }

  syncUI();

  if (mode === 'real') {
    lockTrendSeg();
    var tries = 0, D = null;
    function tick() {
      tries++;
      if (D) {
        var pending = applyReal(D);
        if (!pending || pending.length === 0) { flagReal(); return; }
        if (tries >= 8) {
          /* 重试到上限仍拿不到 echarts 实例 → 这些图沿用原版演示数据（用户定版），明示计数 */
          pending.forEach(function (id) { fb(); });
          flagReal();
          return;
        }
      }
      if (tries < 8) setTimeout(tick, 400);
    }
    fetch(apiUrl, {credentials: 'same-origin', headers: {'Accept': 'application/json'}})
      .then(function (r) { return r.json(); })
      .then(function (j) {
        if (!j || j.success === false) {
          setFlag('demo', '真实数据加载失败（当前显示演示数据）');
          setWatermark(true);
          console.warn('[board] 真实数据取数失败:', j && j.error);
          return;
        }
        D = j;
        tick();
        console.log('[board] 真实数据已加载 @', j.generatedAt);
      })
      .catch(function (e) {
        setFlag('demo', '真实数据加载失败（当前显示演示数据）');
        setWatermark(true);
        console.warn('[board] 真实数据接口异常:', e);
      });
  } else {
    console.log('[board] 演示模式（原版示例数据）');
  }
})();
</script>
""" + END


def main():
    rc = 0
    for src in SRCS:
        if not os.path.exists(src):
            print('SKIP (不存在): %s' % src)
            continue
        raw = open(src, 'rb').read()
        txt = raw.decode('utf-8')
        print('--- %s: %d bytes, %d lines' % (src, len(raw), txt.count('\n') + 1))
        if START in txt and END in txt:
            a = txt.index(START)
            b = txt.index(END) + len(END)
            out = txt[:a] + BLOCK + txt[b:]
            print('    已替换既有切换层（%d -> %d 字符）' % (b - a, len(BLOCK)))
        else:
            low = txt.rfind('</body>')
            if low < 0:
                print('    ABORT: no </body>')
                rc = 1
                continue
            out = txt[:low] + BLOCK + '\n' + txt[low:]
            print('    已追加切换层')
        open(src, 'w', encoding='utf-8', newline='').write(out)
        print('    写回 %d bytes' % len(out.encode('utf-8')))
    return rc


if __name__ == '__main__':
    raise SystemExit(main())
