
var aiAssistDraftData = null;
(function(){
  var box = document.getElementById('aiAssistMsgs');
  if(box && box.children.length === 0){
    aiAssistMsg('bot','你好，我是 AI 开单助手 👓\n\n你可以：\n1. 输入客户姓名、手机号、验光度数\n2. 输入顾客选定的镜架款式、镜片、实收金额（用户直接告知，我不推荐不算价）\n3. 上传验光单照片，我帮你识别度数\n\n我会整理成预开单草稿，你确认后生成付款码给顾客扫码支付。');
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
    var html = (res.message||'').replace(/</g,'&lt;').replace(/\n/g,'<br>');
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
