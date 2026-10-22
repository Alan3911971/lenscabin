/* ======================================================================
 * 我的页 · 数据层（新增）
 * 设计稿的 DOM / class / onclick 一行未改。
 * 只做：员工信息/权限读真实登录态与导购档案，业绩按库里真实字段算，
 *      算不出来的（如试戴转化，guide_id 全 NULL）显示「—」不凑数。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var sc = document.getElementById('sc3');
  // 设计稿的「我的」屏没有滚动容器，内容直接挂在 .screen 下
  var box = sc.querySelector('.scroll') || sc;

  function money(v) {
    return (v === null || v === undefined) ? '—' : F.money0(v);
  }

  function paint(resp) {
    // 接口返回三层：profile（身份）/ permissions（权限）/ performance（业绩）
    var p = resp.profile || {};
    var perf = resp.performance || {};

    // ---- 头像 / 姓名 / 工号 ----
    var prof = sc.querySelector('.mine .prof');
    if (prof) {
      var av = prof.querySelector('.av');
      var nm = prof.querySelector('.info .n');
      var sub = prof.querySelector('.info .r');
      var real = F.dash(p.realName);
      if (av) av.textContent = real ? real.slice(0, 1) : '·';
      if (nm) nm.innerHTML = F.esc(real) +
        ' <span class="bdg">' + F.esc(F.dash(p.role)) + '</span>' +
        (p.guideProfileId ? '' : ' <span class="bdg" style="background:#fef3c7;color:#92400e">非导购</span>');
      if (sub) sub.textContent = '门店 #' + F.dash(p.storeId) + ' · 工号 ' +
        (p.staffId ? ('#' + p.staffId) : '—') +
        (p.guideProfileId ? (' · 导购档案 #' + p.guideProfileId) : ' · 无导购档案');
    }

    // ---- 业绩四行：算不出来的显「—」，不凑数 ----
    var rows = prof ? prof.querySelectorAll('.perf .row .v') : [];
    if (rows[0]) rows[0].textContent = perf.monthOrders === null || perf.monthOrders === undefined ? '—' : (perf.monthOrders + ' 单');
    if (rows[1]) rows[1].textContent = money(perf.monthSales);
    if (rows[2]) rows[2].textContent = money(perf.avgTicket);
    // 试戴转化：分母靠 guide_id；名下试戴为 0 时后端返回 null → 显「暂不可算」
    if (rows[3]) {
      if (perf.tryonConversion === null || perf.tryonConversion === undefined) {
        rows[3].textContent = '— 暂不可算';
        rows[3].style.color = '#b45309';
      } else {
        rows[3].textContent = perf.tryonConversion + '%（名下试戴 ' + perf.tryonCount + '）';
        rows[3].style.color = '';
      }
    }

    // ---- 三个 KPI：接口没给今日/昨日对比，如实说明，不编「↑ 12%」 ----
    var kpis = sc.querySelectorAll('.kpi .k');
    function setKpi(k, val, sub, dn) {
      if (!k) return;
      k.querySelector('.v').textContent = val;
      var d = k.querySelector('.d');
      if (d) { d.textContent = sub; d.className = 'd' + (dn ? ' dn' : ''); }
    }
    setKpi(kpis[0], perf.totalOrders === null || perf.totalOrders === undefined ? '—' : perf.totalOrders,
           '累计成交', false);
    setKpi(kpis[1], money(perf.monthSales), '本月实收', false);
    setKpi(kpis[2], perf.tryonCount === null || perf.tryonCount === undefined ? '—' : perf.tryonCount,
           '名下试戴记录', true);

    // ---- 快捷操作加 297 提现入口（钱的出账，店长天天用）----
    var gh = sc.querySelector('.mgrp .gh');
    if (gh && !sc.querySelector('.m-fission')) {
      var row = document.createElement('div');
      row.className = 'mrow hl m-fission';
      row.setAttribute('onclick', "location.href='fission.html'");
      row.innerHTML = '<span class="ic">💸</span><span class="t">297 提现打款</span>'
        + '<span class="v" id="wdCount">—</span><span class="ar">›</span>';
      gh.parentNode.insertBefore(row, gh.nextSibling);
      AppApi.fissionWithdraws({ status: 'PENDING' }).then(function (r) {
        var el = document.getElementById('wdCount');
        if (!el) return;
        var n = (r && r.success) ? r.pendingCount : null;
        el.textContent = (n === null || n === undefined) ? '—' : (n + ' 笔待打款');
      }).catch(function () {
        var el = document.getElementById('wdCount');
        if (el) el.textContent = '—';
      });
    }

    // ---- 快捷操作里「3 台在线」没有设备状态接口 → 如实说明 ----
    var dev = Array.prototype.filter.call(sc.querySelectorAll('.mrow'),
      function (e) { return /试镜舱设备/.test(e.textContent); })[0];
    if (dev) { var v = dev.querySelector('.v'); if (v) v.textContent = '无状态接口'; }

    // ---- 权限行：用接口真实的三项，不写死角色 ----
    var pm = resp.permissions || {};
    var pbox = sc.querySelectorAll('.mgrp')[1];
    if (pbox) {
      var txt = pbox.querySelector('div[style*="line-height"]');
      if (txt) {
        var yes = [], no = [];
        (pm.canChangePrice ? yes : no).push('改价');
        (pm.canOperateDevice ? yes : no).push('操作试镜舱设备');
        (pm.canViewInventory ? yes : no).push('查看库存');
        txt.innerHTML = '可做：<b style="color:#059669">' +
          (yes.length ? yes.join(' · ') : '（无导购档案，仅基础开单权限）') + '</b><br>' +
          '<span style="color:#a1a1aa">不可做：' + (no.length ? no.join(' · ') : '无') + '</span>';
      }
    }

    window.__READY = true;
  }

  AppApi.my().then(function (r) {
    if (!r.success) {
      var e = document.createElement('div');
      e.style.cssText = 'margin:12px;background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
        'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
      e.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📡</div>' +
        '<b style="color:#52525b">加载失败</b><br>' +
        '<span style="font-size:11px;color:#a1a1aa">' + F.esc(r.message || '网络异常') + '</span>';
      box.appendChild(e);
      toast(sc, r.message || '加载失败');
      return;
    }
    paint(r);
  });

  /* 退出登录：设计稿没这个按钮（原本在设置里），加到右上角齿轮上不改动结构 */
  sc.querySelectorAll('.topbar .tt').forEach(function (el) {
    el.onclick = function () {
      var v = confirm('退出登录？');
      if (v) { AppToken.clear(); location.href = 'login.html'; }
    };
  });
})();
