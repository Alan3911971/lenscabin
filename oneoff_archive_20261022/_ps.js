
function openModal(id){ document.getElementById(id).style.display='flex'; }
function closeModal(id){ document.getElementById(id).style.display='none'; }
function showToast(msg){ alert(msg); }
var PL_PLAT_ICON = { '抖音': '🎵', '快手': '⚡', '小红书': '📕', 'B站': '📺', '视频号': '📹', '头条号': '📰', '微信': '💬', '微博': '🌐', '知乎': '💡', '百家号': '📰' };
function plEsc(s) {
    return String(s === null || s === undefined ? '' : s)
        .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}
function plShort(s, n) {
    s = String(s || '').replace(/\s+/g, ' ').trim();
    return s.length > n ? s.substring(0, n) + '…' : s;
}
/* ===== 审核通过并发布：一平台可绑多账号，默认全选，可临时取消 ===== */
function plAccListOf(v) {
    if (!v) return [];
    if (typeof v === 'string') return v.trim() ? [{ id: v.trim(), name: '' }] : [];
    if (Object.prototype.toString.call(v) === '[object Array]') {
        var out = [];
        for (var i = 0; i < v.length; i++) {
            var x = v[i];
            var o = (typeof x === 'string') ? { id: x, name: '' } : { id: (x && x.id) || '', name: (x && x.name) || '' };
            if (o.id.trim()) out.push({ id: o.id.trim(), name: o.name });
        }
        return out;
    }
    return [];
}
function plPublishConfirm(map) {
    var box = document.getElementById('pubSelList');
    var tip = document.getElementById('pubSelTip');
    var keys = Object.keys(map || {});
    var h = '';
    for (var i = 0; i < keys.length; i++) {
        var p = keys[i];
        var accs = plAccListOf(map[p]);
        if (!accs.length) continue;
        h += '<div style="border:1px solid #e4e4e7;border-radius:10px;padding:12px;margin-bottom:10px;">'
            + '<div style="font-size:13px;font-weight:600;color:#09090b;margin-bottom:6px;">' + (PL_PLAT_ICON[p] || '📣') + ' ' + plEsc(p) + '</div>';
        for (var k = 0; k < accs.length; k++) {
            var label = accs[k].name ? (accs[k].name + '（' + plShort(accs[k].id, 10) + '）') : plShort(accs[k].id, 18);
            h += '<label style="display:flex;align-items:center;gap:8px;padding:5px 0;font-size:13px;color:#374151;cursor:pointer;">'
                + '<input type="checkbox" class="pubSelBox" data-p="' + plEsc(p) + '" data-id="' + plEsc(accs[k].id) + '" checked onchange="plPublishCount()">'
                + '<span>' + plEsc(label) + '</span></label>';
        }
        h += '</div>';
    }
    if (box) box.innerHTML = h || '<div style="font-size:13px;color:#71717a;">没有已绑定账号</div>';
    if (tip) tip.textContent = '默认全选，取消勾选的账号本次不发布。发布后可在「分发」页看每个账号的结果。';
    plPublishCount();
    openModal('publishSelectModal');
}
function plPublishCount() {
    var els = document.querySelectorAll('.pubSelBox');
    var n = 0;
    for (var i = 0; i < els.length; i++) { if (els[i].checked) n++; }
    var el = document.getElementById('pubSelCount');
    if (el) el.textContent = '已选 ' + n + ' 个账号';
}
function plPublishDo() {
    var els = document.querySelectorAll('.pubSelBox');
    var accounts = {};
    var platforms = [];
    for (var i = 0; i < els.length; i++) {
        if (!els[i].checked) continue;
        var p = els[i].getAttribute('data-p');
        var id = els[i].getAttribute('data-id');
        if (!accounts[p]) { accounts[p] = []; platforms.push(p); }
        accounts[p].push(id);
    }
    if (platforms.length === 0) { showToast('至少选择一个账号'); return; }
    closeModal('publishSelectModal');
    plPublishSend({ platforms: platforms, accounts: accounts });
}
function plPublishSend(body) {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var tid = PL_TASK.taskId;
    showToast('审核通过，正在发布…');
    plApi('POST', PL_API + '/' + tid + '/publish', body, function () {
        PL_TASK = null;
        loadPipeline();
        showToast('已发布，请在详情区下方查看各平台结果');
    });
}


var PUB_DEMO = {
  "抖音": [{"id": "69c92aac398e5ae930132536", "name": "门店主号"}, {"id": "69c92aac398e5ae930139999", "name": "员工小号"}],
  "快手": [{"id": "69c92af5546bcc77c0b1bd7b", "name": "门店主号"}],
  "小红书": [{"id": "69c92b95398e5ae9301332b6", "name": "门店种草号"}],
  "哔哩哔哩": [{"id": "69c92bbf1b69ccf11cfdf632", "name": ""}],
  "头条号": [{"id": "69c92bfd398e5ae9301339bb", "name": ""}]
};
function plPublishDo(){
  var els=document.querySelectorAll('.pubSelBox'), accounts={}, platforms=[];
  for(var i=0;i<els.length;i++){ if(!els[i].checked) continue;
    var p=els[i].getAttribute('data-p'), id=els[i].getAttribute('data-id');
    if(!accounts[p]){ accounts[p]=[]; platforms.push(p); } accounts[p].push(id); }
  if(!platforms.length){ alert('至少选择一个账号'); return; }
  alert('本次将发布到：\n'+Object.keys(accounts).map(function(p){ return p+'（'+accounts[p].length+' 个账号）'; }).join('\n'));
}
plPublishConfirm(PUB_DEMO);
