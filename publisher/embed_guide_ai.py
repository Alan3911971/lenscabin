# -*- coding: utf-8 -*-
"""在 guide-orders.html 嵌入 AI 开单助手浮窗（样板）"""
import io

p = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\guide-orders.html'
s = io.open(p, encoding='utf-8').read()

if 'aiAssistFab' in s:
    print('ALREADY_EMBEDDED')
    raise SystemExit

widget = '''
<!-- ===== AI 开单助手（浮窗） ===== -->
<style>
#aiAssistFab{position:fixed;right:24px;bottom:24px;z-index:1050;width:56px;height:56px;border-radius:50%;background:linear-gradient(135deg,#6366f1,#8b5cf6);color:#fff;border:none;box-shadow:0 4px 16px rgba(99,102,241,.45);font-size:22px;cursor:pointer;display:flex;align-items:center;justify-content:center;}
#aiAssistFab:hover{transform:scale(1.06);}
#aiAssistPanel{position:fixed;right:24px;bottom:92px;z-index:1050;width:400px;max-width:calc(100vw - 32px);height:540px;max-height:calc(100vh - 150px);background:#fff;border-radius:16px;box-shadow:0 12px 40px rgba(0,0,0,.2);display:none;flex-direction:column;overflow:hidden;}
#aiAssistPanel.open{display:flex;}
.ai-assist-head{padding:12px 16px;background:linear-gradient(135deg,#6366f1,#8b5cf6);color:#fff;font-weight:600;display:flex;justify-content:space-between;align-items:center;font-size:14px;}
.ai-assist-msgs{flex:1;overflow-y:auto;padding:12px;background:#f8f9fb;}
.ai-msg{margin-bottom:10px;display:flex;flex-direction:column;}
.ai-msg.user{align-items:flex-end;}
.ai-msg .bubble{max-width:84%;padding:8px 12px;border-radius:12px;font-size:13px;line-height:1.55;white-space:pre-wrap;word-break:break-word;}
.ai-msg.user .bubble{background:#6366f1;color:#fff;border-bottom-right-radius:4px;}
.ai-msg.bot .bubble{background:#fff;color:#1a1b1c;border:1px solid #e5e7eb;border-bottom-left-radius:4px;}
.ai-msg .img{max-width:180px;border-radius:8px;margin-top:4px;border:1px solid #e5e7eb;}
.ai-assist-input{display:flex;gap:8px;padding:10px;border-top:1px solid #eef0f3;background:#fff;align-items:flex-end;}
.ai-assist-input textarea{flex:1;border:1px solid #e5e7eb;border-radius:8px;padding:8px 10px;font-size:13px;resize:none;height:38px;line-height:1.4;}
.ai-assist-input button{border:none;border-radius:8px;padding:8px 12px;font-size:13px;cursor:pointer;white-space:nowrap;}
.ai-assist-send{background:#6366f1;color:#fff;}
.ai-assist-upload{background:#f3f4f6;color:#374151;}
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
.ai-assist-loading{display:inline-flex;align-items:center;gap:6px;color:#6b7280;font-size:12.5px;}
.ai-assist-loading .spinner{width:14px;height:14px;border:2px solid #e5e7eb;border-top-color:#6366f1;border-radius:50%;animation:aiSpin .8s linear infinite;}
@keyframes aiSpin{to{transform:rotate(360deg);}}
</style>
<button id="aiAssistFab" title="AI 开单助手"><i class="fas fa-robot"></i></button>
<div id="aiAssistPanel">
  <div class="ai-assist-head"><span><i class="fas fa-robot me-1"></i>AI 开单助手</span><button type="button" onclick="aiAssistToggle(false)" style="background:none;border:none;color:#fff;font-size:18px;cursor:pointer;line-height:1;">&times;</button></div>
  <div class="ai-assist-msgs" id="aiAssistMsgs"></div>
  <div class="ai-assist-input">
    <button type="button" class="ai-assist-upload" onclick="document.getElementById('aiAssistFile').click()" title="上传验光单/眼镜照片"><i class="fas fa-image"></i></button>
    <textarea id="aiAssistInput" placeholder="输入客户信息/验光度数，或上传验光单照片，AI 自动开单…" onkeydown="if(event.key==='Enter'&&!event.shiftKey){event.preventDefault();aiAssistSend();}"></textarea>
    <button type="button" class="ai-assist-send" onclick="aiAssistSend()"><i class="fas fa-paper-plane"></i></button>
    <input type="file" id="aiAssistFile" accept="image/*" style="display:none;" onchange="aiAssistFileChosen(this)">
  </div>
</div>
<script>
var aiAssistDraftData = null;
function aiAssistToggle(open){
  var panel = document.getElementById('aiAssistPanel');
  if(open){ panel.classList.add('open'); document.getElementById('aiAssistInput').focus(); }
  else panel.classList.remove('open');
}
document.getElementById('aiAssistFab').addEventListener('click', function(){
  var panel = document.getElementById('aiAssistPanel');
  if(panel.classList.contains('open')){ panel.classList.remove('open'); return; }
  aiAssistToggle(true);
  if(document.querySelectorAll('#aiAssistMsgs .ai-msg').length === 0){
    aiAssistMsg('bot','你好，我是 AI 开单助手 👓\\n\\n你可以：\\n1. 输入客户姓名、手机号、验光度数\\n2. 输入顾客选定的镜架款式、镜片、实收金额（用户直接告知，我不推荐不算价）\\n3. 上传验光单照片，我帮你识别度数\\n\\n我会整理成预开单草稿，你确认后生成付款码给顾客扫码支付。');
  }
});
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
  var d = aiAssistMsg('bot','<span class="ai-assist-loading"><span class="spinner"></span> AI 思考中…</span>');
  return d;
}
function aiAssistFileChosen(input){
  var f = input.files[0]; if(!f) return;
  var fd = new FormData(); fd.append('file', f);
  aiAssistMsg('user','<img class="img" src="' + URL.createObjectURL(f) + '">');
  var loading = aiAssistLoading();
  fetch('/merchant/api/ai/upload', {method:'POST', body:fd}).then(function(r){return r.json();}).then(function(d){
    if(d.success){
      aiAssistCall('', [d.data.url]);
    }else{
      loading.remove(); aiAssistMsg('bot','上传失败：' + d.message);
    }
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
    box.innerHTML = '<div style="color:#6b7280;font-size:12px;padding:8px;word-break:break-all;">付款链接（请复制到微信打开）：<br>' + codeUrl + '</div>';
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
<script src="https://cdn.jsdelivr.net/npm/qrcodejs@1.0.0/qrcode.min.js"></script>
'''

# 插入到 </body> 前
if '</body>' in s:
    s = s.replace('</body>', widget + '\n</body>', 1)
    io.open(p, 'w', encoding='utf-8', newline='').write(s)
    print('EMBEDDED')
else:
    print('NO_BODY_TAG')
