/* wipfix.js —— 把三个「功能开发中」占位屏换成设计好的界面
   1) s-sys   系统设置：按 biz 传来的 data-syt 切标题与说明（之前没人读这个属性）
   2) s-scanx 扫一扫：取景框 + 明确的「相机未接入」
   3) s-gate  放行台：空态 + 去向
   全部只改 DOM，不请求任何接口。 */
(function () {
  var META = {
    sys:   { ic: '充', h: '模型充值', path: 'AI 工作台 › 额度与充值',
             d: '充值和额度直接扣钱，手机上不开放支付入口，避免误充到错的账套。' },
    dict:  { ic: '典', h: '字典配置', path: '设置 › 字典配置',
             d: '品类、材质、镜片类型这层数据被所有商品和筛选共用，改一处波及全店。' },
    param: { ic: '参', h: '系统参数', path: '设置 › 系统参数',
             d: '开关、时限、阈值决定下单与加工的流程走向，改错会卡单。' },
    log:   { ic: '志', h: '监控日志', path: '设置 › 操作日志',
             d: '谁在什么时候改了什么，只在电脑端可查，手机端不开放。' }
  };

  function esc(v) { return String(v == null ? '' : v); }

  function sysHTML(m) {
    return '' +
      '<div class="wipv"><div class="ic">' + m.ic + '</div>' +
      '<h2>' + esc(m.h) + '</h2><p>' + esc(m.d) + '</p></div>' +
      '<div class="grp"><b>这里能做什么</b></div>' +
      '<div class="olist">' +
        '<div class="orow"><span>电脑端路径</span><span class="v">' + esc(m.path) + '</span></div>' +
        '<div class="orow"><span>手机端</span><span class="v">不开放修改</span></div>' +
        '<div class="orow"><span>需要谁操作</span><span class="v">店长 / 平台管理员</span></div>' +
      '</div>' +
      '<div class="grp"><b>手机上还能做的</b></div>' +
      '<div class="olist">' +
        '<div class="orow"><span>改登录密码</span><span class="v">我的 › 修改密码</span></div>' +
        '<div class="orow"><span>看门店与角色</span><span class="v">我的</span></div>' +
      '</div>' +
      '<div class="xnote">这一屏没有调用任何接口，说明文字就是当前的真实状态：App 端没有这些写接口。</div>';
  }

  var SCAN = '' +
    '<div class="scanv">' +
      '<div class="scanv-frame">' +
        '<i class="cc tl"></i><i class="cc tr"></i><i class="cc bl"></i><i class="cc br"></i>' +
        '<div class="scanv-laser"></div>' +
      '</div>' +
      '<div class="scanv-t">把顾客的核销码放进框内</div>' +
      '<div class="scanv-n">相机与识别尚未接入 App，现在扫不会有结果<br>核销请用电脑端或收银设备</div>' +
    '</div>' +
    '<div class="grp"><b>今日</b></div>' +
    '<div class="olist">' +
      '<div class="orow"><span>会员礼包核销</span><span class="v">0</span></div>' +
      '<div class="orow"><span>顾客码开单</span><span class="v">0</span></div>' +
      '<div class="orow"><span>数据来源</span><span class="v">本机计次，非服务端</span></div>' +
    '</div>' +
    '<div class="xnote">扫码能力要做，需要先接相机权限与核销码解析接口；现在这一屏只到界面为止。</div>';

  var GATE = '' +
    '<div class="emptyv"><div class="ic">闸</div><b>没有待放行的内容</b>' +
    '<p>内容流水线每一步产出都要人工过闸。<br>有产出时，这里会按时间排队。</p></div>' +
    '<div class="grp"><b>过闸之后</b></div>' +
    '<div class="olist">' +
      '<div class="orow"><span>放行</span><span class="v">写入发布台账</span></div>' +
      '<div class="orow"><span>驳回</span><span class="v">退回流水线重做</span></div>' +
      '<div class="orow"><span>作废</span><span class="v">本条不再出现</span></div>' +
    '</div>' +
    '<div class="xnote">放行台的数据来自内容流水线；当前队列为空，所以没有可操作条目。</div>' +
    '<div class="t-acts" style="margin-top:14px">' +
      '<button class="btn ghost" style="width:100%" data-go="pipe">去看内容流水线</button>' +
    '</div>';

  function fill(id, html) {
    var sc = document.getElementById(id);
    if (!sc) return null;
    var box = sc.querySelector('.scroll');
    if (!box) return null;
    box.innerHTML = html;
    return box;
  }

  var applied = null;

  function applySys() {
    var scr = document.getElementById('s-sys');
    if (!scr || !scr.classList.contains('on')) return;
    var t = window.__SYS_T || 'sys';
    if (applied === t) return;
    var m = META[t] || META.sys;
    var h1 = scr.querySelector('.topbar h1');
    if (h1) h1.textContent = m.h;
    fill('s-sys', sysHTML(m));
    applied = t;
  }

  function once(id, html) {
    var scr = document.getElementById(id);
    if (!scr || scr.getAttribute('data-wipfix')) return;
    var box = scr.querySelector('.scroll');
    if (box && box.querySelector('.scr-wip')) {
      box.innerHTML = html;
      scr.setAttribute('data-wipfix', '1');
    }
  }

  document.addEventListener('click', function (e) {
    var b = e.target && e.target.closest ? e.target.closest('[data-syt]') : null;
    if (b) { window.__SYS_T = b.getAttribute('data-syt'); applied = null; }
    var g = e.target && e.target.closest ? e.target.closest('[data-go="sys"]') : null;
    if (g && !g.getAttribute('data-syt')) { window.__SYS_T = 'sys'; applied = null; }
  }, true);

  function tick() {
    once('s-scanx', SCAN);
    once('s-gate', GATE);
    applySys();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', function () { tick(); setInterval(tick, 500); });
  } else {
    tick(); setInterval(tick, 500);
  }
})();
