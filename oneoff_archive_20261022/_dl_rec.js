/* ======================================================================
 * 记录页 · 数据层（新增）
 * 设计稿的 DOM / class / onclick 一行未改。
 * 只做：试戴记录/订单/顾客三个 tab 读真实数据，未归属标「待归属」，
 *      「用这次记录开单」如实说明只能带顾客+镜架（试戴表没有处方列）。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var sc = document.getElementById('sc1');
  var box = sc.querySelector('.scroll');
  var stat = sc.querySelector('.dstat');
  var tab = 'tryon';
  var kw = '';

  var SRC_CN = { 'DEVICE': '设备', 'PC': '电脑', 'ONLINE': '线上', 'MOBILE': '手机', 'KIOSK': '试镜舱' };
  function srcCn(s) { return SRC_CN[s] || '—'; }

  function rec(o) {
    var el = document.createElement('div');
    el.className = 'rc';
    // guide_id 全为 NULL → 如实标「待归属」，不替用户决定业绩属于谁
    var own = o.guideId ? '' : ' <span class="tag tg-err">待归属</span>';
    var nm = o.customerName;
    // 库里 11 个会员有 4 个名字是 NULL 或 wx_ 开头 → 兜底显示脱敏手机号
    var name = nm;
    if (!name || /^wx_/.test(name)) name = F.phone(o.customerPhone);
    el.innerHTML =
      '<div class="ph">👤<span class="src">' + F.esc(srcCn(o.source)) + '</span></div>' +
      '<div class="bd">' +
        '<div class="nm">' + F.esc(F.dash(name)) + own + '</div>' +
        '<div class="ph2">' + F.esc(F.phone(o.customerPhone)) + ' · ' + F.ago(o.createdAt) +
          (o.durationSec ? ' · 时长 ' + Math.round(o.durationSec / 60) + '分' + (o.durationSec % 60) + '秒' : '') +
          '</div>' +
        '<div class="meta">' +
          '<div class="r"><span>🕶</span><span>' +
            (o.frameName ? F.esc(o.frameName) : '<b style="color:#b45309">未记录试戴镜架</b>') + '</span></div>' +
          '<div class="r"><span>📷</span><span>试戴照 <b>' +
            (o.hasImages ? '已留证' : '未留证') + '</b></span></div>' +
          '<div class="r"><span>🔗</span><span>' +
            (o.boundOrderNo ? '已开单 ' + F.esc(o.boundOrderNo) : '未开单') +
            (o.guideId ? '' : ' · 未归属导购') + '</span></div>' +
        '</div>' +
        '<div class="acts">' +
          '<button class="b" onclick="claimDlg(' + o.id + ')">' + (o.guideId ? '已归属' : '认领') + '</button>' +
          '<button class="b pri" onclick="openOrder(' + o.id + ')">用这次记录开单</button>' +
        '</div>' +
      '</div>';
    return el;
  }

  function orderCard(o) {
    var el = document.createElement('div');
    el.className = 'rc';
    el.innerHTML =
      '<div class="ph">🧾<span class="src">' + F.esc(F.dash(o.orderSource)) + '</span></div>' +
      '<div class="bd">' +
        '<div class="nm">' + F.esc(F.dash(o.consumerName)) + '</div>' +
        '<div class="ph2">' + F.esc(F.dash(o.orderNo)) + ' · ' + F.ago(o.createdAt) + '</div>' +
        '<div class="meta">' +
          '<div class="r"><span>💰</span><span>实收 ' + F.esc(F.money0(o.actualPayAmount)) + '</span></div>' +
          '<div class="r"><span>📦</span><span>' +
            (o.frameName ? F.esc(o.frameName) : '—') +
            (o.lensName ? ' + ' + F.esc(o.lensName) : '') + '</span></div>' +
          '<div class="r"><span>👓</span><span>' + (rxBrief(o) || '处方未录入') + '</span></div>' +
        '</div>' +
        '<div class="acts"><button class="b pri" onclick="location.href=\'orders.html?id=' + o.id + '\'">看订单</button></div>' +
      '</div>';
    return el;
  }

  function rxBrief(o) {
    if (o.leftSph === null && o.rightSph === null) return null;
    var p = [];
    if (o.rightSph !== null) p.push('右 ' + F.rxEye(o.rightSph, o.rightCyl, o.rightAxis));
    if (o.leftSph !== null) p.push('左 ' + F.rxEye(o.leftSph, o.leftCyl, o.leftAxis));
    return p.join(' · ');
  }

  function paintStat(s) {
    if (!stat) return;
    var vs = stat.querySelectorAll('.d .v');
    if (vs[0]) vs[0].textContent = s.week7 === null || s.week7 === undefined ? '—' : s.week7;
    if (vs[1]) vs[1].textContent = s.today === null || s.today === undefined ? '—' : s.today;
    if (vs[2]) vs[2].textContent = s.unassigned === null || s.unassigned === undefined ? '—' : s.unassigned;
  }

  function paintChips(c) {
    var chips = sc.querySelectorAll('.chips .chip');
    var names = ['试戴记录', '我的订单', '顾客', '现场建档'];
    var vals = [c.tryon, c.orders, c.members, 0];
    for (var i = 0; i < chips.length && i < 4; i++) {
      // 「现场建档」没有数据源（没有建档日志表），显示「—」而不是编一个数
      chips[i].innerHTML = names[i] + ' <span class="c">' +
        (vals[i] === null || vals[i] === undefined ? '—' : vals[i]) + '</span>';
      chips[i].classList.toggle('on', tab === ['tryon', 'orders', 'members'][i]);
      chips[i].onclick = function () { tab = this.getAttribute('data-t'); load(); };
      chips[i].setAttribute('data-t', ['tryon', 'orders', 'members', 'created'][i]);
    }
  }

  function clearBox() {
    var olds = [];
    var n = box.firstChild;
    while (n) { var nx = n.nextSibling; if (n !== stat) olds.push(n); n = nx; }
    olds.forEach(function (e) { box.removeChild(e); });
  }

  function emptyBox(title, sub) {
    var e = document.createElement('div');
    e.style.cssText = 'background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
      'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
    e.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📭</div>' +
      '<b style="color:#52525b">' + title + '</b><br>' +
      '<span style="font-size:11px;color:#a1a1aa">' + sub + '</span>';
    box.appendChild(e);
  }

  function load() {
    if (kw) {
      AppApi.orders({ keyword: kw, size: 30 }).then(function (r) {
        clearBox();
        if (!r.success || !r.list || !r.list.length) {
          emptyBox('没搜到「' + kw + '」', '换个关键词，或清空搜索框');
          return;
        }
        r.list.forEach(function (o) { box.appendChild(orderCard(o)); });
        window.__READY = true;
      });
      return;
    }
    if (tab === 'orders') {
      AppApi.orders({ size: 30 }).then(function (r) {
        clearBox();
        var c = r.counts || {};
        paintChips({ tryon: null, orders: r.total, members: null });
        if (!r.list || !r.list.length) { emptyBox('本店还没有订单', '开单后会出现在这里'); return; }
        r.list.forEach(function (o) { box.appendChild(orderCard(o)); });
        window.__READY = true;
      });
      return;
    }
    if (tab === 'members') {
      // 顾客 tab 没有独立接口（后台 customers 路由未开放 JSON），如实说明
      clearBox();
      emptyBox('顾客档案暂未接入', '后台顾客页是页面式路由，接口补齐后可查');
      window.__READY = true;
      return;
    }
    if (tab === 'created') {
      clearBox();
      emptyBox('现场建档记录暂未接入', '系统没有建档日志表，无法统计');
      window.__READY = true;
      return;
    }
    // 默认：试戴记录
    AppApi.tryonRecords({ size: 30 }).then(function (r) {
      clearBox();
      if (!r.success) {
        clearBox();
        emptyBox('加载失败', (r.message || '网络异常') + ' —— 下拉重试或检查网络');
        toast(sc, r.message || '加载失败');
        return;
      }
      paintChips({ tryon: r.total, orders: null, members: null });
      paintStat(r.stats || {});
      if (!r.list || !r.list.length) { emptyBox('本店还没有试戴记录', '顾客在试镜舱试戴后会记录在这里'); return; }
      r.list.forEach(function (o) { box.appendChild(rec(o)); });
      window.__READY = true;
    });
  }

  /* 认领试戴记录（店长可分配给指定导购） */
  function claimDlg(id) {
    var v = prompt('认领为自己名下？\n输入数字=归属给第 N 号导购档案；直接回车=认领给自己');
    if (v === null) return;
    var gid = v.trim() ? parseInt(v.trim(), 10) : null;
    AppApi.claimTryon(id, gid).then(function (r) {
      if (r.success) { toast(sc, r.message || '已处理'); load(); }
      else toast(sc, r.message || '认领失败');
    });
  }

  /* 用这次记录开单：只带得出顾客+镜架（试戴表没有处方列） */
  function openOrder(id) {
    AppApi.tryonRecords({ size: 30 }).then(function (r) {
      var o = (r.list || []).filter(function (x) { return String(x.id) === String(id); })[0];
      if (!o) { toast(sc, '记录不存在'); return; }
      var nm = o.customerName;
      if (!nm || /^wx_/.test(nm)) nm = '';
      toast(sc, '带入 顾客' + (nm ? ('：' + nm) : '') + ' + 手机号' +
        (o.frameName ? ' + 试戴镜架' : '') +
        '。试戴记录表没有处方字段，度数要另外验光或手填');
      sessionStorage.setItem('lc_from_tryon', JSON.stringify({
        id: o.id, consumerName: nm, consumerPhone: o.customerPhone, frameName: o.frameName
      }));
      setTimeout(function () { location.href = 'order.html?from=tryon'; }, 600);
    });
  }

  /* 搜索：监听输入框（设计稿的 input 没有绑事件，这里补上，不改结构） */
  var inp = sc.querySelector('.searchbar input');
  if (inp) {
    inp.addEventListener('input', function () {
      kw = this.value.trim();
      if (!kw) { load(); return; }
      clearTimeout(inp._tm);
      inp._tm = setTimeout(load, 300);
    });
  }

  load();
})();
