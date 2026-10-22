# -*- coding: utf-8 -*-
"""组织架构改造预览页生成器
从改后的 pipeline.html 抽取：<style> + 架构图 DOM + ORG_TEAMS/绑定/showPerson JS，
注入桩函数屏蔽真实 XHR，产出可离线打开的静态预览。
"""
import io, re, sys

SRC = 'mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html'
OUT = '_preview_orgarch_v2.html'

s = io.open(SRC, encoding='utf-8').read()

styles = re.findall(r'<style[^>]*>(.*?)</style>', s, re.S)

i = s.index(u'AGENT 组织架构')
st = s.rindex('<div class="sec-title"', 0, i)
en = s.index('class="modal-mask"', i)
org = s[st:en]

js_from = s.index('var ORG_TEAMS = {')
js_to = s.index('/* ===== 真实数据聚合')
app_js = s[js_from:js_to]

html = u"""<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<title>组织架构改造预览 · 13 个 Agent 团队</title>
<style>
body{margin:0;font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;background:#f8fafc;color:#09090b}
.wrap{padding:24px;max-width:1180px;margin:0 auto}
.demo-note{background:#fffbeb;border:1px solid #fde68a;border-radius:10px;padding:12px 16px;margin-bottom:18px;font-size:13px;color:#78350f;line-height:1.7}
.demo-note b{color:#92400e}
""" + ('\n'.join(styles)) + u"""
</style></head>
<body><div class="wrap">

<div class="demo-note">
  <b>预览说明</b>：这是改造后的组织架构图静态预览，数据为<b>注入的演示值</b>，用于验证渲染与交互。
  真实环境数据来自 <code>/merchant/api/agent-team/members</code>。
  <br>点击任意团队的「＋绑定」可打开绑定弹窗；点击已绑定成员可查看成员详情。
  <br><b>状态三态</b>：无人 → 待绑定员工（黄）｜有人未授权 → 待授权（黄）｜已就绪 → 运作中（绿）
</div>

""" + org + u"""

</div>

<div class="modal-mask" id="bindStaffMask" style="display:none;">
  <div class="modal" style="display:block;height:auto;position:static;">
    <div class="modal-head">
      <div class="team-icon" id="bsIcon" style="background:#f4f4f5;color:#71717a;">⚙️</div>
      <div><div class="modal-title" id="bsTitle">绑定员工</div><div class="modal-sub" id="bsSub"></div></div>
      <button class="modal-close" onclick="closeBindStaff()">✕</button>
    </div>
    <div class="form-row">
      <div class="form-label">选择员工 <span>来自门店员工花名册</span></div>
      <select id="bsStaffSel"><option value="">加载中…</option></select>
    </div>
    <div id="bsHint" style="font-size:12px;color:#71717a;line-height:1.7;background:#f8fafc;border:1px solid #f1f1f3;border-radius:10px;padding:10px 12px;margin-top:14px;"></div>
    <div class="modal-foot">
      <button class="cancel" style="background:#f4f4f5;color:#52525b;margin-right:10px;" onclick="closeBindStaff()">取消</button>
      <button onclick="confirmBindStaff()">确认绑定</button>
    </div>
  </div>
</div>

<div class="modal-mask" id="personMask" style="display:none;">
  <div class="modal" style="display:block;height:auto;position:static;">
    <div class="modal-head">
      <div><div class="modal-title" id="pTitle">成员详情</div><div class="modal-sub">员工任务与状态</div></div>
      <button class="modal-close" onclick="closePerson()">✕</button>
    </div>
    <div id="pContent"></div>
  </div>
</div>

<script>
""" + app_js + u"""

/* ============ 预览桩：屏蔽真实网络请求，注入演示数据 ============ */
var _STAFF = [
  {id:11,staffId:3,staffName:'陈静',staffRole:'店长',staffPhone:'13800000001',bindAt:'2026-10-15 09:12',wxReady:true},
  {id:12,staffId:5,staffName:'刘洋',staffRole:'店员',staffPhone:'13800000002',bindAt:'2026-10-14 16:20',wxReady:false},
  {id:13,staffId:7,staffName:'周颖',staffRole:'导购',staffPhone:'13800000003',bindAt:'2026-10-13 11:05',wxReady:true}
];
var _MOCK = {
  'order':   [_STAFF[0]],
  'goods':   [_STAFF[1]],
  'stock':   [_STAFF[2]],
  'service': [],
  'data':    [],
  'finance': [],
  'tech':    []
};

function loadStaffOptions(k){
  var sel = document.getElementById('bsStaffSel');
  if (!sel) return;
  var h = '<option value="">请选择员工…</option>';
  for (var i=0;i<_STAFF.length;i++){
    h += '<option value="'+_STAFF[i].staffId+'">'+_STAFF[i].staffName+' · '+_STAFF[i].staffRole+' · '+_STAFF[i].staffPhone+'</option>';
  }
  sel.innerHTML = h;
}
function loadOrgStaffs(k){
  var list = _MOCK[k] || [];
  var meta = ORG_TEAMS[k];
  if (!meta) return;
  var body = document.getElementById((ORG_MEMBER_IDS[k]||'')+'-members');
  var cnt  = document.getElementById('f-'+k);
  var st   = document.getElementById('s-'+k);
  if (TEAMS[k]) {
    TEAMS[k].members = list.map(function(m){
      return {
        id:'staff-'+m.staffId, real:1,
        avatar:(m.staffName||'员').charAt(0),
        avatarBg: meta.iconBg||'#f4f4f5', avatarFg: meta.iconFg||'#71717a',
        name:m.staffName, role:m.staffRole||'操作员',
        doing: m.wxReady ? '已就绪，可承接任务' : '待授权（需本人扫码确认）',
        recent: m.bindAt ? ('绑定于 '+String(m.bindAt).slice(0,10)) : '',
        done:0, total:1, bindId:m.id
      };
    });
  }
  if (body) {
    if (!list.length) { body.innerHTML = '<div class="tm-empty">待绑定员工</div>'; }
    else {
      var h='';
      for (var i=0;i<list.length;i++){
        var m=list[i];
        h += '<div class="tm-row" onclick="event.stopPropagation();showPerson(\\'staff-'+m.staffId+'\\')">'
           + '<span class="tm-avatar" style="background:'+(meta.iconBg||'#f4f4f5')+';color:'+(meta.iconFg||'#71717a')+';">'+(m.staffName||'员').charAt(0)+'</span>'
           + '<div class="tm-info"><span class="tm-name">'+m.staffName+'</span> <span class="tm-role">'+(m.staffRole||'操作员')+'</span></div>'
           + '<span class="tm-doing">'+(m.wxReady?'已就绪':'待扫码授权')+'</span></div>';
      }
      body.innerHTML = h;
    }
  }
  if (cnt) cnt.textContent = list.length ? ('已绑定 '+list.length+' 名员工') : '待绑定员工';
  if (st) {
    var ready = list.filter(function(m){ return m.wxReady; }).length;
    if (!list.length)      { st.setAttribute('style','background:#fef3c7;color:#b45309;'); st.textContent='● 待绑定员工'; }
    else if (!ready)       { st.setAttribute('style','background:#fef3c7;color:#b45309;'); st.textContent='● 待授权'; }
    else                   { st.setAttribute('style','background:#dcfce7;color:#16a34a;'); st.textContent='● 运作中'; }
  }
}
function confirmBindStaff(){
  var sel = document.getElementById('bsStaffSel');
  var sid = sel && sel.value;
  if (!sid) { showToast('请先选择员工'); return; }
  var k = BIND_CTX.teamKey;
  var exist = _MOCK[k] || [];
  for (var i=0;i<_STAFF.length;i++){
    if (String(_STAFF[i].staffId) === String(sid) && !exist.some(function(m){return m.staffId==_STAFF[i].staffId;})) {
      _MOCK[k] = exist.concat([_STAFF[i]]);
      break;
    }
  }
  showToast('已绑定到 ' + (ORG_TEAMS[k]?ORG_TEAMS[k].title:k));
  closeBindStaff();
  loadOrgStaffs(k);
}
/* KPI 桩：用生产库真实数据（2026-10-15 查询结果）
   finance.settlements=1 有通道；额外演示一个 null 场景 → 显示「—」 */
function loadOrgKpi(){
  var real = {
    order:   { todayOrders:0,  pendingProcess:58 },
    goods:   { onSale:11,      totalSku:15 },
    stock:   { skuTracked:10,  lowStock:3 },
    service: { open:5,         sessions:5 },
    data:    { orders:88,      refunds:16 },
    finance: { settlements:1 }
  };
  renderOrgKpi(real);
}
/* 演示：无通道场景。把 finance 置为 null 看「—」效果 */
function loadOrgKpiDemoNoChannel(){ renderOrgKpi({order:real_order(),goods:null,stock:null,service:null,data:null,finance:null}); }
function real_order(){ return {todayOrders:0, pendingProcess:58}; }

function showToast(m){
  var t = document.createElement('div');
  t.textContent = m;
  t.style.cssText = 'position:fixed;left:50%;top:24px;transform:translateX(-50%);background:#09090b;color:#fff;padding:10px 20px;border-radius:8px;font-size:13px;z-index:9999;';
  document.body.appendChild(t);
  setTimeout(function(){ t.remove(); }, 1600);
}
function closeBindStaff(){ var m=document.getElementById('bindStaffMask'); if(m) m.style.display='none'; }
function closePerson(){ var m=document.getElementById('personMask'); if(m) m.style.display='none'; }
function backToTeam(){ closePerson(); }
function openWxCreate(){}
function switchTab(){}
function enterTeamWork(){}
function closeTeamModal(){ var m=document.getElementById('modalMask'); if(m) m.style.display='none'; }

window.__ERRORS = [];
window.addEventListener('error', function(e){ window.__ERRORS.push(e.message); console.error('JS_ERROR:', e.message); });

loadAllOrgStaffs();
</script>
</body></html>"""

io.open(OUT, 'w', encoding='utf-8', newline='').write(html)
print('生成 %s  %d bytes' % (OUT, len(html)))
