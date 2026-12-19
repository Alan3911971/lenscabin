/**
 * LensCabin 客服悬浮窗口组件
 * 功能：AI自动回复、转人工、发图片、10秒小视频
 */
(function(){
  var API_BASE = '/api/v1/customer-service';
  var _sessionId = null;
  var _isOpen = false;
  var _unread = 0;
  var _mediaRecorder = null;
  var _recordChunks = [];
  var _isRecording = false;

  // 悬浮按钮
  var btn = document.createElement('div');
  btn.id = 'cs-float-btn';
  btn.innerHTML = '<svg viewBox="0 0 24 24" width="28" height="28" fill="none"><path d="M12 2C6.48 2 2 6.48 2 12v4c0 1.1.9 2 2 2h2v-6H4c0-4.42 3.58-8 8-8s8 3.58 8 8h2v6h-2v6h2c1.1 0 2-.9 2-2v-4c0-5.52-4.48-10-10-10z" fill="#fff"/><circle cx="8.5" cy="11" r="1.5" fill="#fff"/><circle cx="15.5" cy="11" r="1.5" fill="#fff"/></svg>';
  btn.style.cssText = 'position:fixed;right:24px;bottom:24px;width:56px;height:56px;background:linear-gradient(135deg,#1a1a1a,#333);border-radius:50%;display:flex;align-items:center;justify-content:center;cursor:pointer;box-shadow:0 4px 16px rgba(0,0,0,0.2);z-index:9998;transition:transform 0.2s;'; if(window.innerWidth < 768){ btn.style.cssText = 'position:fixed;right:16px;bottom:16px;width:48px;height:48px;background:linear-gradient(135deg,#1a1a1a,#333);border-radius:50%;display:flex;align-items:center;justify-content:center;cursor:pointer;box-shadow:0 4px 16px rgba(0,0,0,0.2);z-index:9998;'; }
  btn.onmouseenter = function(){ btn.style.transform='scale(1.1)'; };
  btn.onmouseleave = function(){ btn.style.transform='scale(1)'; };
  btn.onclick = toggleChat;
  document.body.appendChild(btn);

  var badge = document.createElement('div');
  badge.id = 'cs-badge';
  badge.style.cssText = 'position:absolute;top:-4px;right:-4px;background:#e74c3c;color:#fff;font-size:11px;min-width:18px;height:18px;border-radius:9px;display:none;align-items:center;justify-content:center;padding:0 5px;font-weight:bold;';
  btn.appendChild(badge);

  // 聊天窗口
  var panel = document.createElement('div');
  panel.id = 'cs-panel';
  panel.style.cssText = 'position:fixed;right:24px;bottom:96px;width:380px;height:560px;background:#fff;border-radius:16px;box-shadow:0 8px 32px rgba(0,0,0,0.15);display:none;flex-direction:column;z-index:9999;overflow:hidden;'; if(window.innerWidth < 768){ panel.style.cssText = 'position:fixed;top:0;left:0;right:0;bottom:0;width:100%;height:100%;background:#fff;display:none;flex-direction:column;z-index:9999;overflow:hidden;'; }
  panel.innerHTML = '<div style="background:linear-gradient(135deg,#1a1a1a,#333);color:#fff;padding:16px 20px;display:flex;justify-content:space-between;align-items:center;"><div><div style="font-size:16px;font-weight:600">LensCabin 客服</div><div style="font-size:12px;opacity:0.8;margin-top:2px"><span style="display:inline-block;width:8px;height:8px;background:#2ecc71;border-radius:50%;margin-right:6px"></span>AI客服在线</div></div><div style="display:flex;gap:8px"><button id="cs-transfer" style="background:rgba(255,255,255,0.15);border:none;color:#fff;padding:6px 12px;border-radius:6px;font-size:12px;cursor:pointer">转人工</button><button id="cs-close" style="background:none;border:none;color:#fff;font-size:20px;cursor:pointer;padding:0 4px">&times;</button></div></div><div id="cs-messages" style="flex:1;overflow-y:auto;padding:16px;background:#f7f8fa"></div><div id="cs-preview" style="display:none;padding:8px 16px;background:#f0f0f0;border-top:1px solid #eee"><div style="display:flex;align-items:center;gap:8px"><img id="cs-preview-img" style="max-width:60px;max-height:60px;border-radius:8px;display:none"><video id="cs-preview-video" style="max-width:80px;max-height:60px;border-radius:8px;display:none" controls></video><span id="cs-preview-name" style="font-size:12px;color:#666;flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap"></span><button id="cs-preview-cancel" style="background:none;border:none;color:#999;cursor:pointer;font-size:16px">&times;</button></div></div><div style="padding:10px 16px;border-top:1px solid #eee;background:#fff"><div style="display:flex;gap:6px;align-items:center;margin-bottom:8px"><button id="cs-img-btn" title="发送图片" style="background:none;border:none;cursor:pointer;padding:4px;font-size:18px">🖼️</button><button id="cs-video-btn" title="录制小视频" style="background:none;border:none;cursor:pointer;padding:4px;font-size:18px">🎬</button><span id="cs-record-tip" style="font-size:11px;color:#999;display:none">正在录制... <span id="cs-record-time">0</span>/10秒</span></div><div style="display:flex;gap:8px"><input id="cs-input" type="text" placeholder="请输入您的问题..." style="flex:1;padding:10px 14px;border:1px solid #ddd;border-radius:8px;font-size:14px;outline:none"><button id="cs-send" style="background:#1a1a1a;color:#fff;border:none;padding:10px 20px;border-radius:8px;font-size:14px;cursor:pointer">发送</button></div><input type="file" id="cs-file-input" accept="image/*" style="display:none"><input type="file" id="cs-video-input" accept="video/*" style="display:none"></div>';
  document.body.appendChild(panel);

  document.getElementById('cs-close').onclick = toggleChat;
  document.getElementById('cs-send').onclick = sendMessage;
  document.getElementById('cs-transfer').onclick = transferToHuman;
  document.getElementById('cs-input').onkeypress = function(e){ if(e.key==='Enter') sendMessage(); };
  document.getElementById('cs-img-btn').onclick = function(){ document.getElementById('cs-file-input').click(); };
  document.getElementById('cs-video-btn').onclick = toggleRecord;
  document.getElementById('cs-file-input').onchange = handleImageSelect;
  document.getElementById('cs-video-input').onchange = handleVideoSelect;
  document.getElementById('cs-preview-cancel').onclick = cancelPreview;

  function toggleChat(){
    _isOpen = !_isOpen;
    panel.style.display = _isOpen ? 'flex' : 'none';
    if(_isOpen){
      _unread=0; badge.style.display='none';
      if(window.innerWidth < 768){ document.body.style.overflow='hidden'; }
      if(!_sessionId) initSession();
      setTimeout(function(){ document.getElementById('cs-messages').scrollTop=999999; },100);
    } else {
      document.body.style.overflow='';
    }
  }

  function initSession(){
    var user = JSON.parse(localStorage.getItem('lenscabin_user')||'{}');
    addMessage('ai','您好！我是LensCabin AI客服小助手，很高兴为您服务。您可以发送文字、图片或10秒小视频来描述您的问题。');
    fetch(API_BASE+'/sessions',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({user_id:user.id||0,user_name:user.nickname||'访客',phone:user.phone||''})}).then(function(r){return r.json()}).then(function(d){ if(d.data&&d.data.id){ _sessionId=d.data.id; loadHistory(); } }).catch(function(){});
  }

  function loadHistory(){
    if(!_sessionId) return;
    fetch(API_BASE+'/sessions/'+_sessionId+'/messages').then(function(r){return r.json()}).then(function(d){ if(d.data&&d.data.length){ document.getElementById('cs-messages').innerHTML=''; d.data.forEach(function(m){ addMessage(m.sender==='user'?'user':'ai',m.content,m.type,m.created_at,true); }); } }).catch(function(){});
  }

  function sendMessage(){
    var input = document.getElementById('cs-input');
    var text = input.value.trim();
    if(!text) return;
    input.value='';
    addMessage('user',text,'text');
    if(_sessionId){ fetch(API_BASE+'/sessions/'+_sessionId+'/messages',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({content:text,sender:'user',type:'text'})}).then(function(r){return r.json()}).then(function(d){ if(d.data&&d.data.reply) addMessage('ai',d.data.reply,'text'); else setTimeout(function(){ addMessage('ai','感谢您的咨询，人工客服将尽快为您处理。','text'); },800); }).catch(function(){ setTimeout(function(){ addMessage('ai','网络连接异常，请稍后重试。','text'); },500); }); } else { setTimeout(function(){ addMessage('ai','感谢您的咨询！如需更详细的解答，请点击"转人工"。','text'); },600); }
  }

  function handleImageSelect(e){
    var file = e.target.files[0];
    if(!file) return;
    if(file.size > 5*1024*1024){ alert('图片大小不能超过5MB'); return; }
    var reader = new FileReader();
    reader.onload = function(ev){
      showPreview('image', ev.target.result, file.name);
    };
    reader.readAsDataURL(file);
    e.target.value='';
  }

  function handleVideoSelect(e){
    var file = e.target.files[0];
    if(!file) return;
    if(file.size > 20*1024*1024){ alert('视频大小不能超过20MB'); return; }
    var reader = new FileReader();
    reader.onload = function(ev){
      showPreview('video', ev.target.result, file.name);
    };
    reader.readAsDataURL(file);
    e.target.value='';
  }

  function showPreview(type, dataUrl, name){
    var preview = document.getElementById('cs-preview');
    var img = document.getElementById('cs-preview-img');
    var video = document.getElementById('cs-preview-video');
    preview.style.display='block';
    document.getElementById('cs-preview-name').textContent = name;
    if(type==='image'){ img.src=dataUrl; img.style.display='block'; video.style.display='none'; }
    else { video.src=dataUrl; video.style.display='block'; img.style.display='none'; }
    preview.dataset.type = type;
    preview.dataset.data = dataUrl;
    preview.dataset.name = name;
    document.getElementById('cs-send').textContent = '发送';
    document.getElementById('cs-send').onclick = sendMedia;
  }

  function cancelPreview(){
    document.getElementById('cs-preview').style.display='none';
    document.getElementById('cs-send').textContent='发送';
    document.getElementById('cs-send').onclick=sendMessage;
  }

  function sendMedia(){
    var preview = document.getElementById('cs-preview');
    var type = preview.dataset.type;
    var dataUrl = preview.dataset.data;
    var name = preview.dataset.name;
    addMessage('user', dataUrl, type);
    cancelPreview();
    if(_sessionId){
      fetch(API_BASE+'/sessions/'+_sessionId+'/messages',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({content:dataUrl.substring(0,100)+'...',sender:'user',type:type,media_url:dataUrl})}).then(function(r){return r.json()}).then(function(d){ if(d.data&&d.data.reply) addMessage('ai',d.data.reply,'text'); else setTimeout(function(){ addMessage('ai','已收到您的'+(type==='image'?'图片':'视频')+'，AI正在分析中...','text'); },500); }).catch(function(){});
    } else {
      setTimeout(function(){ addMessage('ai','已收到您的'+(type==='image'?'图片':'视频')+'，如需人工协助请点击"转人工"。','text'); },600);
    }
  }

  function toggleRecord(){
    if(_isRecording){ stopRecord(); return; }
    startRecord();
  }

  function startRecord(){
    navigator.mediaDevices.getUserMedia({video:true,audio:true}).then(function(stream){
      _mediaRecorder = new MediaRecorder(stream);
      _recordChunks = [];
      _mediaRecorder.ondataavailable = function(e){ _recordChunks.push(e.data); };
      _mediaRecorder.onstop = function(){
        var blob = new Blob(_recordChunks,{type:'video/webm'});
        var reader = new FileReader();
        reader.onload = function(ev){ showPreview('video', ev.target.result, '录制视频.webm'); };
        reader.readAsDataURL(blob);
        stream.getTracks().forEach(function(t){ t.stop(); });
      };
      _mediaRecorder.start();
      _isRecording = true;
      document.getElementById('cs-record-tip').style.display='inline';
      document.getElementById('cs-video-btn').style.background='#e74c3c';
      document.getElementById('cs-video-btn').style.borderRadius='50%';
      var seconds = 0;
      var timer = setInterval(function(){
        seconds++;
        document.getElementById('cs-record-time').textContent = seconds;
        if(seconds >= 10){ clearInterval(timer); stopRecord(); }
      }, 1000);
      _recordTimer = timer;
    }).catch(function(err){
      alert('无法访问摄像头：'+err.message+'，请选择视频文件发送');
      document.getElementById('cs-video-input').click();
    });
  }

  function stopRecord(){
    if(_mediaRecorder && _isRecording){
      _mediaRecorder.stop();
      _isRecording = false;
      clearInterval(_recordTimer);
      document.getElementById('cs-record-tip').style.display='none';
      document.getElementById('cs-video-btn').style.background='none';
    }
  }

  function transferToHuman(){
    if(!_sessionId){ addMessage('ai','正在为您转接人工客服...','text'); return; }
    fetch(API_BASE+'/sessions/'+_sessionId+'/transfer',{method:'POST'}).then(function(r){return r.json()}).then(function(d){ addMessage('ai','已为您转接人工客服，客服人员将尽快回复您，请稍候...','text'); document.getElementById('cs-transfer').textContent='等待人工'; document.getElementById('cs-transfer').disabled=true; }).catch(function(){ addMessage('ai','已为您登记，人工客服将尽快联系您。','text'); });
  }

  function addMessage(type, text, msgType, time, noScroll){
    var container = document.getElementById('cs-messages');
    var div = document.createElement('div');
    div.style.cssText='margin-bottom:12px;display:flex;'+(type==='user'?'justify-content:flex-end':'justify-content:flex-start');
    var bubble = document.createElement('div');
    bubble.style.cssText='max-width:75%;padding:10px 14px;border-radius:12px;font-size:14px;line-height:1.5;word-break:break-word;'+(type==='user'?'background:#1a1a1a;color:#fff;border-bottom-right-radius:4px;':'background:#fff;color:#333;border:1px solid #eee;border-bottom-left-radius:4px;');
    if(msgType==='image'){
      bubble.innerHTML = '<img src="'+text+'" style="max-width:200px;max-height:200px;border-radius:8px;display:block">';
      bubble.style.padding='4px';
    } else if(msgType==='video'){
      bubble.innerHTML = '<video src="'+text+'" controls style="max-width:200px;max-height:200px;border-radius:8px;display:block"></video>';
      bubble.style.padding='4px';
    } else {
      bubble.textContent = text;
    }
    div.appendChild(bubble);
    container.appendChild(div);
    if(!noScroll) container.scrollTop=999999;
  }

  setInterval(function(){
    if(!_isOpen||!_sessionId) return;
    fetch(API_BASE+'/sessions/'+_sessionId+'/messages?since='+Date.now()).then(function(r){return r.json()}).then(function(d){ if(d.data&&d.data.length){ d.data.forEach(function(m){ if(m.sender==='human'||m.sender==='agent') addMessage('ai','[人工客服] '+m.content,'text'); }); } }).catch(function(){});
  },5000);

  console.log('[LensCabin客服] 组件已加载（支持文字/图片/10秒视频）');
})();