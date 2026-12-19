# -*- coding: utf-8 -*-
"""生成「大屏 演示/真实 数据切换」静态预览页（规矩 2：先预览，确认后再动正式模板）。

做法：读原版 merchant-board-fullscreen.html，**只在 </body> 前追加一段切换层**，
原版 DOM / 样式 / 脚本一行不改（演示模式 = 原版渲染结果，零风险）。

真实数据来自生产库 2026-10-11 14:50 实测（lenscabin_com）：
  门店 3 / 订单 88（今日 0）/ 销售额 19347.36 / 退款 16 / 试戴设备 15 / 试戴 101
  商品 8（门店商品 15）/ 导购 6 / 微信联系人 345 / 发布任务 22（成功 18 失败 4）
"""
import io
import os

SRC = os.path.join('mod-merchant', 'src', 'main', 'resources', 'templates',
                   'merchant', 'merchant-board-fullscreen.html')
OUT = '_preview_board_toggle.html'

BLOCK = r"""
<!-- ============================================================
     演示/真实 数据切换层（2026-10-11 新增，原版 DOM 与脚本未改动）
     演示模式 = 原版渲染结果（假数据，用于给客户演示）
     真实模式 = 生产库实测值；无数据的模块显示「暂无数据」而不是编数字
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
.nodata-mask{position:absolute;inset:0;background:rgba(9,9,11,.80);display:flex;align-items:center;
  justify-content:center;color:#a1a1aa;font-size:12px;border-radius:4px;z-index:5;
  font-family:system-ui,"Microsoft YaHei",sans-serif;letter-spacing:1px}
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
  /* ---------- 真实数据（生产库 2026-10-11 14:50 实测） ---------- */
  var REAL = {
    kpi: {
      '今日交易额': ['¥0', '累计 ¥19,347.36'],
      '今日订单数': ['0', '累计 88 笔'],
      '客单价': ['¥219.9', '累计口径 19347.36 / 88'],
      '退款率': ['18.2%', '退款 16 笔 / 订单 88 笔'],
      '在线门店': ['3', 'ACTIVE 3 家'],
      '在岗导购': ['6', '人均订单 14.7 笔'],
      '试戴机在线': ['15', '累计试戴 101 人次'],
      '在售商品': ['8', '门店商品 15 款']
    },
    ranks: {
      storeRank: [
        {name: 'Demo门店-旗舰店', val: '¥19,347.36', pct: 100},
        {name: '试镜仓体验店(河西)', val: '¥0.00', pct: 0},
        {name: '试镜仓体验店(新街口)', val: '¥0.00', pct: 0}
      ],
      tryRank: [
        {name: 'TC-MINIAPP', val: '30 次', pct: 100},
        {name: 'TC-KIOSK001', val: '7 次', pct: 23},
        {name: 'TRYON-DEV-002', val: '2 次', pct: 7},
        {name: 'TRYON-DEV-003', val: '1 次', pct: 3}
      ],
      stockAlert: null, guideRank: null, contentRank: null, stockAlertDetail: null
    },
    /* 有真数据的表格：订单（lc_spectacle_order 最近 8 条） */
    tables: {
      orderTable: [
        ['API1790693388291', 'PENDING', '428.00', '2026-09-29 22:49'],
        ['API1790667570753', 'PENDING', '418.00', '2026-09-29 15:39'],
        ['API1790651204213', 'PENDING', '428.00', '2026-09-29 11:06'],
        ['API1790650841930', 'PENDING', '428.00', '2026-09-29 11:00'],
        ['API1790645280261', 'PENDING', '716.00', '2026-09-29 09:28'],
        ['API1790645280129', 'PENDING', '358.00', '2026-09-29 09:28'],
        ['API1789822358809', 'PENDING', '0.01', '2026-09-19 20:52'],
        ['API1789818521138', 'PENDING', '0.01', '2026-09-19 19:48']
      ],
      guideTable: null, inventoryTable: null, marketingTable: null,
      financeTable: null, agentTable: null, logTable: null
    },
    /* 有真数据的图表（覆盖 series[0].data / xAxis.data） */
    charts: {
      chartTrend: {x: ['09-09','09-11','09-13','09-14','09-15','09-19','09-29'], y: [6, 3, 1, 4, 15, 22, 6]},
      chartTryRecord: {x: ['09-19','09-22','09-28','09-30','10-07','10-08','10-09','10-10'], y: [9, 7, 1, 1, 4, 2, 3, 2]},
      chartStoreCompare: {x: ['Demo门店-旗舰店','河西体验店','新街口体验店'], y: [19347.36, 0, 0]}
    },
    /* 真实模式下无数据来源的图表 → 遮罩「暂无数据」 */
    chartNodata: ['chartOrderChannel','chartOrderType','chartCategory','chartChannel','chartFlow',
      'chartFunnel','chartRevenue','chartIncomeType','chartRefund','chartInventory','chartMarketing',
      'chartMktChannel','chartPlatform','chartContentFlow','chartComment','chartVideoEffect',
      'chartOutType','chartAgentLoad','chartAgentStatus','chartErrorLog','chartSystem']
  };

  var KEY = 'lenscabinBoardMode';
  var mode = 'real';
  try { mode = localStorage.getItem(KEY) || 'real'; } catch (e) {}

  function noDataLi() {
    return '<li class="rank-empty">暂无数据（生产库无记录）</li>';
  }
  function renderRankEl(el, d) {
    if (!d) { el.innerHTML = noDataLi(); return; }
    el.innerHTML = d.map(function (x, i) {
      return '<li class="rank-item"><span class="rank-num">' + (i + 1) + '</span>'
        + '<span class="rank-name">' + x.name + '</span>'
        + '<span class="rank-val">' + x.val + '</span>'
        + '<div class="rank-bar"><div class="rank-bar-fill" style="width:' + x.pct + '%"></div></div></li>';
    }).join('');
  }
  function maskChart(id) {
    var el = document.getElementById(id);
    if (!el || el.querySelector('.nodata-mask')) return;
    el.style.position = 'relative';
    var m = document.createElement('div');
    m.className = 'nodata-mask';
    m.textContent = '暂无数据';
    el.appendChild(m);
  }
  function setChartData(id, cfg) {
    var el = document.getElementById(id);
    if (!el || typeof echarts === 'undefined') return;
    var ins = null;
    try { ins = echarts.getInstanceByDom(el); } catch (e) {}
    if (!ins) return;
    try {
      var op = ins.getOption();
      var patch = {};
      if (op.xAxis && op.xAxis.length) {
        patch.xAxis = [{data: cfg.x}];
      }
      if (op.series && op.series.length) {
        var s = [];
        for (var i = 0; i < op.series.length; i++) {
          s.push(i === 0 ? {data: cfg.y} : {});
        }
        patch.series = s;
      }
      ins.setOption(patch);
    } catch (e) {
      maskChart(id);
    }
  }

  function applyReal() {
    /* KPI 卡 */
    var cards = document.querySelectorAll('.kpi-card');
    for (var i = 0; i < cards.length; i++) {
      var lab = cards[i].querySelector('.kpi-label');
      if (!lab) continue;
      var r = REAL.kpi[lab.textContent.trim()];
      if (!r) continue;
      var val = cards[i].querySelector('.kpi-value');
      var sub = cards[i].querySelector('.kpi-sub');
      if (val) {
        var u = val.querySelector('.unit');
        val.innerHTML = r[0] + (u ? u.outerHTML : '');
      }
      if (sub) sub.innerHTML = r[1];
    }
    /* 排行 */
    Object.keys(REAL.ranks).forEach(function (id) {
      var el = document.getElementById(id);
      if (el) renderRankEl(el, REAL.ranks[id]);
    });
    /* 表格 */
    Object.keys(REAL.tables).forEach(function (id) {
      var el = document.getElementById(id);
      if (!el) return;
      var rows = REAL.tables[id];
      if (!rows) {
        var col = el.closest('table') ? el.closest('table').querySelectorAll('thead th').length : 4;
        el.innerHTML = '<tr><td colspan="' + (col || 4) + '" style="text-align:center;'
          + 'padding:18px;color:#71717a;font-size:12px">暂无数据（生产库无记录）</td></tr>';
        return;
      }
      el.innerHTML = rows.map(function (r) {
        var st = r[1] === 'PAID' ? 'tag-green' : (r[1] === 'REFUNDED' ? 'tag-red' : 'tag-gold');
        return '<tr><td style="font-family:var(--mono);font-size:11px">' + r[0] + '</td>'
          + '<td>—</td><td>—</td><td>Demo门店-旗舰店</td><td>—</td>'
          + '<td class="num">¥' + r[2] + '</td>'
          + '<td><span class="tag ' + st + '">' + r[1] + '</span></td>'
          + '<td style="font-family:var(--mono);font-size:11px;color:var(--text-dim)">' + r[3] + '</td></tr>';
      }).join('');
    });
    /* 图表 */
    Object.keys(REAL.charts).forEach(function (id) { setChartData(id, REAL.charts[id]); });
    REAL.chartNodata.forEach(maskChart);
  }

  function syncUI() {
    var flag = document.getElementById('boardModeFlag');
    var btn = document.getElementById('boardModeBtn');
    var wm = document.getElementById('boardDemoWatermark');
    if (!flag || !btn) return;
    if (mode === 'real') {
      flag.className = 'real';
      flag.textContent = '真实数据';
      btn.textContent = '切到演示数据';
      if (wm) wm.className = '';
    } else {
      flag.className = 'demo';
      flag.textContent = '演示数据（非真实）';
      btn.textContent = '切回真实数据';
      if (wm) wm.className = 'on';
    }
  }

  var btnEl = document.getElementById('boardModeBtn');
  if (btnEl) {
    btnEl.addEventListener('click', function () {
      mode = (mode === 'real') ? 'demo' : 'real';
      try { localStorage.setItem(KEY, mode); } catch (e) {}
      location.reload();
    });
  }

  if (mode === 'real') applyReal();
  syncUI();
  console.log('[board] mode =', mode);
})();
</script>
"""


def main():
    raw = open(SRC, 'rb').read()
    txt = raw.decode('utf-8')
    print('source: %d bytes, %d lines' % (len(raw), txt.count('\n') + 1))
    print('th:* 属性数 =', txt.count('th:'))
    low = txt.rfind('</body>')
    if low < 0:
        print('ABORT: no </body>')
        return 1
    out = txt[:low] + BLOCK + '\n' + txt[low:]
    open(OUT, 'w', encoding='utf-8', newline='').write(out)
    print('wrote %s (%d bytes)' % (OUT, len(out.encode('utf-8'))))
    print('原版内容是否被改动:', txt[:low] == out[:len(txt[:low])])
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
