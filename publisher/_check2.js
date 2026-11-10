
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
    aiAssistMsg('bot','你好，我是 AI 开单助手 👓\n\n你可以：\n1. 直接输入客户姓名、手机号、验光度数\n2. 上传验光单照片，我帮你识别度数\n3. 上传顾客照片，我推荐镜架\n\n我会生成预开单草稿，你确认后填入表单。');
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
      rows += '<div class="ai-draft-row"><span>推荐镜架</span><b>' + (d.recommendedFrame||'-') + '</b></div>';
      rows += '<div class="ai-draft-row"><span>推荐镜片</span><b>' + (d.recommendedLens||'-') + '</b></div>';
      rows += '<div class="ai-draft-row"><span>合计金额</span><b>¥' + (d.totalAmount||0) + '</b></div>';
      aiAssistMsg('bot', '<div class="ai-draft-card"><h6><i class="fas fa-file-invoice me-1"></i>预开单草稿</h6>' + rows + '<button type="button" class="ai-fill-btn" onclick="aiAssistFill()"><i class="fas fa-magic me-1"></i>填入开单表单</button></div>');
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
  setVal('lensSpecs', d.recommendedLens);
  if(d.totalAmount) setVal('actualAmountInput', d.totalAmount);
  alert('已填入开单表单，请核对顾客资料、验光处置单和价格后提交。');
}
