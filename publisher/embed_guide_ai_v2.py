# -*- coding: utf-8 -*-
"""guide-orders 重构：左侧手动开单表单 + 右侧半屏 AI 面板（v2）"""
import io, re

p = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\guide-orders.html'
s = io.open(p, encoding='utf-8').read()

# 1. 移除旧浮窗段（aiAssistFab）
fab_idx = s.find('aiAssistFab')
if fab_idx >= 0:
    style_start = s.rfind('<style>', 0, fab_idx)
    style_end = s.find('</style>', fab_idx)
    script_start = s.find('<script>', style_end)
    script_end = s.find('</script>', script_start)
    del_start = style_start
    del_end = script_end + len('</script>')
    comment_start = s.rfind('<!-- =====', 0, style_start)
    if comment_start >= 0:
        del_start = comment_start
    s = s[:del_start] + s[del_end:].lstrip('\n')
    print('stripped old widget')

# 2. 移除可能残留的 qrcodejs script
s = s.replace('<script src="https://cdn.jsdelivr.net/npm/qrcodejs@1.0.0/qrcode.min.js"></script>\n', '')

# 3. 锚点
anchor_form_start = '<div class="card border-0 shadow-sm mb-3" style="border-radius:10px">'
anchor_form_end = '</form></div></div>'
if anchor_form_start not in s or anchor_form_end not in s:
    print('ANCHOR_NOT_FOUND')
    raise SystemExit
print('anchors ok')

# 4. 左右分栏 + 右侧 AI 面板
left_open = ('<div class="ai-split" style="display:flex;gap:20px;align-items:flex-start;">'
             '<div class="ai-left" style="flex:1;min-width:0;">')

right_panel = '''
</div>
<div class="ai-right" style="width:400px;flex-shrink:0;position:sticky;top:70px;align-self:flex-start;">
  <div class="card border-0 shadow-sm" style="border-radius:10px;">
    <div class="card-header py-2" style="background:linear-gradient(135deg,#6366f1,#8b5cf6);color:#fff;font-weight:600;display:flex;justify-content:space-between;align-items:center;border-radius:10px 10px 0 0;">
      <span><i class="fas fa-robot me-1"></i>AI 开单助手</span>
      <span style="font-size:11px;opacity:.9;font-weight:400;">员工微信可同步下单</span>
    </div>
    <div id="aiAssistMsgs" style="height:52vh;overflow-y:auto;padding:12px;background:#f8f9fb;border-left:1px solid #eef0f3;border-right:1px solid #eef0f3;"></div>
    <div class="card-footer" style="display:flex;gap:8px;align-items:flex-end;padding:10px;background:#fff;">
      <button type="button" class="btn btn-light btn-sm" onclick="document.getElementById('aiAssistFile').click()" title="上传验光单/眼镜照片"><i class="fas fa-image"></i></button>
      <textarea id="aiAssistInput" class="form-control form-control-sm" rows="1" placeholder="输入客户信息/验光处置单/镜架/镜片/实收金额…" style="resize:none;" onkeydown="if(event.key==='Enter'&&!event.shiftKey){event.preventDefault();aiAssistSend();}"></textarea>
      <button type="button" class="btn btn-primary btn-sm" onclick="aiAssistSend()"><i class="fas fa-paper-plane"></i></button>
      <input type="file" id="aiAssistFile" accept="image/*" style="display:none;" onchange="aiAssistFileChosen(this)">
    </div>
  </div>
</div>
</div>
<script src="https://cdn.jsdelivr.net/npm/qrcodejs@1.0.0/qrcode.min.js"></script>
'''

# 5. AI 脚本（常驻面板版）
ai_script = '''
<style>
.ai-msg{margin-bottom:10px;display:flex;flex-direction:column;}
.ai-msg.user{align-items:flex-end;}
.ai-msg .bubble{max-width:84%;padding:8px 12px;border-radius:12px;font-size:13px;line-height:1.55;white-space:pre-wrap;word-break:break-word;}
.ai-msg.user .bubble{background:#6366f1;color:#fff;border-bottom-right-radius:4px;}
.ai-msg.bot .bubble{background:#fff;color:#1a1b1c;border:1px solid #e5e7eb;border-bottom-left-radius:4px;}
.ai-msg .img{max-width:180px;border-radius:8px;margin-top:4px;border:1px solid #e5e7eb;}
.ai-assist-loading{display:inline-flex;align-items:center;gap:6px;color:#6b7280;font-size:12.5px;}
.ai-assist-loading .spinner{width:14px;height:14px;border:2px solid #e5e7eb;border-top-color:#6366f1;border-radius:50%;animation:aiSpin .8s linear infinite;}
@keyframes aiSpin{to{transform:rotate(360deg);}}
.ai-draft-card{background:#fffbeb;border:1px solid #fde68a;border-radius:10px;padding:10px 12px;margin:8px 0;font-size:12.5px;}
.ai-draft-card h6{margin:0 0 6px;color:#92400e;font-size:13px;}
.ai-draft-row{display:flex;justify-content:space-between;margin:2px 0;color:#57534e;}
.ai-draft-row b{color:#1a1b1c;text-align:right;}
.ai-fill-btn{background:#f59e0b;color:#fff;border:none;border-radius:8px;padding:7px 14px;font-size:12.5px;cursor:pointer;margin-top:8px;width:100%;font-weight:600;}
.ai-fill-btn:hover{background:#d97706;}
.ai-pay-btn{background:#16a34a;color:#fff;border:none;border-radius:8px;padding:7px 14px;font-size:12.5px;cursor:pointer;margin-top:6px;width:100%;font-weight:600;}
.ai-pay-btn:hover{background:#15803d;}
.ai-qr-box{text-align:center;padding:12px;background:#fff;border:1px solid #e5e7eb;border-radius:10px;margin:8px 0;}
.ai-qr-box .amt{font-weight:700;font-size:15px;color:#16a34a;margin-bottom:8px;}
.ai-qr-box .ono{color:#6b7280;font-size:12px;margin-top:6px;}
@media (max-width: 992px){ .ai-split{flex-direction:column;} .ai-right{width:100% !important;position:static !important;} }
</style>
<script>
var aiAssistDraftData = null;
(function(){
  var box = document.getElementById('aiAssistMsgs');
  if(box && box.children.length === 0){
    aiAssistMsg('bot','你好，我是 AI 开单助手 👓\\n\\n你可以：\\n1. 输入客户姓名、手机号、验光度数\\n2. 输入顾客选定的镜架款式、镜片、实收金额（用户直接告知，我不推荐不算价）\\n3. 上传验光单照片，我帮你识别度数\\n\\n我会整理成预开单草稿，你确认后生成付款码给顾客扫码支付。');
  }
})();
function aiAssistMsg(role, html){
  var box = document.getElementById('aiAssistMsgs');
  var div = document.createElement('div');
  div.className = 'ai-msg ' + role;
  div.innerHTML = '<div class="bubble">' + html + '</div>';
  box.appendChild(div);
  box.scrollTop = box.scrollHeight;
  return div;
}
function aiAssistLoading(){
  return aiAssistMsg('bot','<span class="ai-assist-loading"><span class="spinner"></span> AI 处理中…</span>');
}
function aiAssistFileChosen(input){
  var f = input.files[0]; if(!f) return;
  var fd = new FormData(); fd.append('file', f);
  aiAssistMsg('user','<img class="img" src="' + URL.createObjectURL(f) + '">');
  var loading = aiAssistLoading();
  fetch('/merchant/api/ai/upload', {method:'POST', body:fd}).then(function(r){return r.json();}).then(function(d){
    if(d.success){ aiAssistCall('', [d.data.url]); }
    else{ loading.remove(); aiAssistMsg('bot','上传失败：' + d.message); }
  }).catch(function(e){ loading.remove(); aiAssistMsg('bot','上传异常，请重试'); });
  input.value = '';
}
function aiAssistSend(){
  var input = document.getElementById('aiAssistInput');
  var text = input.value.trim();
  if(!text) return;
  input.value = '';
  aiAssistMsg('user', text.replace(/</g,'&lt;'));
  aiAssistCall(text, []);
}
function aiAssistCall(text, imageUrls){
  var loading = aiAssistLoading();
  var body = {agentType:'ORDER_ASSIST', userInput:text, imageUrls:imageUrls||[]};
  fetch('/merchant/api/ai/chat', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(body)}).then(function(r){return r.json();}).then(function(res){
    loading.remove();
    if(!res.success){ aiAssistMsg('bot','出错了：' + (res.message||res.errorMessage||'未知错误')); return; }
    var html = (res.message||'').replace(/</g,'&lt;').replace(/\\n/g,'<br>');
    aiAssistMsg('bot', html);
    if(res.draftType && res.draftData){
      aiAssistDraftData = res.draftData;
      var d = res.draftData;
      var p = {};
      try{ p = JSON.parse(d.prescription||'{}'); }catch(e){}
      var rows = '';
      rows += '<div class="ai-draft-row"><span>客户</span><b>' + (d.customerName||'-') + ' ' + (d.customerPhone||'') + '</b></div>';
      if(p.leftSph!==undefined) rows += '<div class="ai-draft-row"><span>左眼</span><b>' + p.leftSph + ' / 散光' + (p.leftCyl||0) + '</b></div>';
      if(p.rightSph!==undefined) rows += '<div class="ai-draft-row"><span>右眼</span><b>' + p.rightSph + ' / 散光' + (p.rightCyl||0) + '</b></div>';
      rows += '<div class="ai-draft-row"><span>镜架</span><b>' + (d.frameName||'-') + '</b></div>';
      rows += '<div class="ai-draft-row"><span>镜片</span><b>' + (d.lensName||'-') + '</b></div>';
      rows += '<div class="ai-draft-row"><span>实收金额</span><b>¥' + (d.actualAmount||0) + '</b></div>';
      if(d.missingInfo && d.missingInfo.length) rows += '<div style="color:#dc2626;margin-top:4px;">还缺：' + d.missingInfo.join('、') + '</div>';
      aiAssistMsg('bot', '<div class="ai-draft-card"><h6><i class="fas fa-file-invoice me-1"></i>预开单草稿</h6>' + rows + '<button type="button" class="ai-fill-btn" onclick="aiAssistFill()"><i class="fas fa-magic me-1"></i>填入开单表单</button><button type="button" class="ai-pay-btn" onclick="aiAssistPay()"><i class="fas fa-qrcode me-1"></i>确认开单并生成付款码</button></div>');
    }
    if(res.suggestions && res.suggestions.length){
      var s = res.suggestions.map(function(x){return '• ' + x;}).join('<br>');
      aiAssistMsg('bot', s);
    }
  }).catch(function(e){ loading.remove(); aiAssistMsg('bot','网络异常，请重试'); });
}
function aiAssistFill(){
  var d = aiAssistDraftData; if(!d){ alert('暂无草稿可填入'); return; }
  function setVal(name, val){ var el = document.querySelector('[name="'+name+'"]'); if(el && val!==undefined && val!==null && val!=='') el.value = val; }
  setVal('consumerName', d.customerName);
  setVal('consumerPhone', d.customerPhone);
  var p = {};
  try{ p = JSON.parse(d.prescription||'{}'); }catch(e){}
  if(p.leftSph!==undefined) setVal('leftDegree', p.leftSph);
  if(p.leftCyl!==undefined && p.leftCyl) setVal('leftAstigmatism', p.leftCyl);
  if(p.rightSph!==undefined) setVal('rightDegree', p.rightSph);
  if(p.rightCyl!==undefined && p.rightCyl) setVal('rightAstigmatism', p.rightCyl);
  setVal('lensSpecs', d.lensName);
  if(d.actualAmount) setVal('actualAmountInput', d.actualAmount);
  alert('已填入开单表单，请核对顾客资料、验光处置单和价格后提交。');
}
function aiAssistPay(){
  var d = aiAssistDraftData; if(!d){ alert('暂无草稿可开单'); return; }
  if(!d.actualAmount || Number(d.actualAmount) <= 0){ alert('请先确认实收金额'); return; }
  var p = {};
  try{ p = JSON.parse(d.prescription||'{}'); }catch(e){}
  var body = {
    storeId: 1,
    customerName: d.customerName,
    customerPhone: d.customerPhone,
    prescription: p,
    frameName: d.frameName,
    lensName: d.lensName,
    actualAmount: Number(d.actualAmount),
    notes: d.notes||''
  };
  aiAssistMsg('bot','正在生成付款码…');
  fetch('/merchant/api/pay/native', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(body)}).then(function(r){return r.json();}).then(function(res){
    if(!res.success){ aiAssistMsg('bot','开单失败：' + res.message); return; }
    var qrHtml = '<div class="ai-qr-box"><div class="amt">请顾客扫码支付 ¥' + res.amount + '</div>';
    qrHtml += '<div id="aiQrImg"></div>';
    qrHtml += '<div class="ono">订单号：' + res.orderNo + '</div>';
    qrHtml += '<div style="color:#6b7280;font-size:12px;">支付成功后自动确认收款</div></div>';
    aiAssistMsg('bot', qrHtml);
    renderQr(res.codeUrl);
    aiAssistPollPay(res.orderId);
  }).catch(function(e){ aiAssistMsg('bot','网络异常，请重试'); });
}
function renderQr(codeUrl){
  var box = document.getElementById('aiQrImg');
  if(!box) return;
  if(typeof QRCode === 'function'){
    new QRCode(box, {text: codeUrl, width: 180, height: 180});
  }else{
    box.innerHTML = '<div style="color:#6b7280;font-size:12px;padding:8px;word-break:break-all;">付款链接：<br>' + codeUrl + '</div>';
  }
}
function aiAssistPollPay(orderId){
  var t = setInterval(function(){
    fetch('/merchant/api/pay/status?orderId=' + orderId).then(function(r){return r.json();}).then(function(res){
      if(res.paid){
        clearInterval(t);
        aiAssistMsg('bot','<div style="color:#16a34a;font-weight:600;">✅ 已收款 ¥' + res.amount + '，开单完成！</div><div style="color:#6b7280;font-size:12px;">订单号：' + res.orderNo + '，可在订单管理查看。</div>');
      }
    }).catch(function(){});
  }, 3000);
}
</script>
'''

# 6. 执行插入
s = s.replace(anchor_form_start, left_open + anchor_form_start, 1)
s = s.replace(anchor_form_end, anchor_form_end + right_panel + ai_script, 1)

io.open(p, 'w', encoding='utf-8', newline='').write(s)
print('LAYOUT_V2_EMBEDDED')
