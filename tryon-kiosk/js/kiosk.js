/**
 * LensCabin AI Glasses Try-On Kiosk
 * Windows touchscreen | Camera → Face analysis → Pick → AI Try-On
 */
var kiosk = {
  API: '/api/v1/device',
  config: {deviceSn:null, deviceKey:null, storeId:null, storeName:'', deviceName:'', tryonQuota:0},
  state: {photoCaptured:null, frames:[], heartbeatTimer:null,
          faceAnalysis:null, recommendedIds:[], submittedFrames:{}},

  // ─── Activate ───
  activate: function(){
    var sn = D('deviceSn').value.trim(), key = D('deviceKey').value.trim();
    if(!sn||!key) return D('activate-error').textContent='Enter SN and Key';
    var self=this;
    fetch(this.API+'/activate',{method:'POST',headers:{'Content-Type':'application/json'},
      body:JSON.stringify({deviceSn:sn,deviceKey:key})})
    .then(function(r){return r.json()})
    .then(function(d){
      if(d.success){
        self.config.deviceSn=sn;self.config.deviceKey=key;
        self.config.storeId=d.storeId;self.config.storeName=d.storeName||'Store';
        self.config.deviceName=d.deviceName||'Kiosk';self.config.tryonQuota=d.tryonQuota||0;
        D('activate-error').textContent='';self.enterMain();self.startHeartbeat()
      }else D('activate-error').textContent=d.message||'Activation failed'
    })
    .catch(function(e){D('activate-error').textContent='Connection failed: '+e.message})
  },

  enterMain: function(){
    showPage('page-main');
    D('storeName').textContent=this.config.storeName;
    D('deviceName').textContent=this.config.deviceName;
    this.updateQuota();this.loadFrames();this.startCamera();this.setStep(1)
  },

  updateQuota: function(){D('quotaDisplay').textContent='Quota: '+this.config.tryonQuota},

  // ─── Camera ───
  startCamera: function(){
    var v=D('video');
    if(navigator.mediaDevices&&navigator.mediaDevices.getUserMedia)
      navigator.mediaDevices.getUserMedia({video:{facingMode:'user',width:{ideal:720},height:{ideal:960}}})
        .then(function(s){v.srcObject=s}).catch(function(){});
    D('overlay').style.display='';D('result-overlay').style.display='none'
  },

  // ─── Capture → Analyze ───
  capture: function(){
    var v=D('video'),c=D('canvas');
    c.width=v.videoWidth||720;c.height=v.videoHeight||960;
    c.getContext('2d').drawImage(v,0,0);
    this.state.photoCaptured=c.toDataURL('image/jpeg',0.8);
    this.state.submittedFrames={};
    D('overlay').style.display='none';D('btn-capture').style.display='none';
    D('face-info').style.display='none';
    this.setStep(2);this.analyzeFace()
  },

  analyzeFace: function(){
    var self=this;D('analyze-status').style.display='';D('analyze-status').textContent='Analyzing...';
    fetch(this.API+'/analyze',{method:'POST',headers:{'Content-Type':'application/json'},
      body:JSON.stringify({deviceSn:self.config.deviceSn,photoBase64:self.state.photoCaptured,limit:20})})
    .then(function(r){return r.json()})
    .then(function(d){
      D('analyze-status').style.display='none';self.setStep(3);
      if(d.success){
        self.state.faceAnalysis=d;self.state.recommendedIds=[];
        if(d.recommendations)for(var i=0;i<d.recommendations.length;i++)
          self.state.recommendedIds.push(d.recommendations[i].frameId);
        self.showFaceInfo(d);self.renderFrames()
      }else{D('analyze-status').textContent='Analysis failed, retake'}
    })
    .catch(function(){
      D('analyze-status').style.display='none';self.setStep(3);
      self.state.faceAnalysis={faceShape:'OVAL',faceName:'Oval',advice:'',confidence:.6};
      self.state.recommendedIds=[];self.showFaceInfo(self.state.faceAnalysis);self.renderFrames()})
  },

  showFaceInfo: function(d){
    D('face-info').style.display='block';
    D('face-shape-name').textContent='\u{1F9CD} Face: '+(d.faceName||'')+' ('+(d.faceShape||'')+')';
    D('face-shape-advice').textContent=d.advice||'Click a pair of glasses below to try on';
    D('face-shape-confidence').textContent='Match: '+Math.round((d.confidence||0)*100)+'%';
    D('rec-count').textContent=(d.recommendations?d.recommendations.length:0)+' recommendations';
  },

  // ─── Load Frames ───
  loadFrames: function(){
    var self=this;
    fetch('/api/v1/store/'+this.config.storeId+'/frames')
    .then(function(r){return r.json()})
    .then(function(d){self.state.frames=d.frames||[];self.renderFrames()})
    .catch(function(){
      self.state.frames=[
        {id:1,name:'Classic TR90',frameShape:'SQUARE',retailPrice:199,brand:'LensCabin',frameMaterial:'TR90'},
        {id:2,name:'Titanium Business',frameShape:'RECTANGLE',retailPrice:399,brand:'LensCabin',frameMaterial:'Titanium'},
        {id:3,name:'Baolong Classic',frameShape:'ROUND',retailPrice:599,brand:'Baolong',frameMaterial:'Metal'}];
      self.renderFrames()})
  },

  renderFrames: function(){
    var grid=D('frameGrid');grid.innerHTML='';
    var self=this;
    for(var i=0;i<this.state.frames.length;i++){
      var f=this.state.frames[i];
      var status=this.state.submittedFrames[f.id];
      var card=document.createElement('div');
      card.className='frame-card';
      if(this.state.recommendedIds.indexOf(f.id)>=0)card.classList.add('active');
      if(status==='success')card.classList.add('submitted');
      if(status==='loading')card.classList.add('loading');
      if(status==='error')card.classList.add('error');

      var isRec=this.state.recommendedIds.indexOf(f.id)>=0;
      var badge='',statusText='',statusClass='';
      if(status==='success'){badge='<span class="frame-badge badge-done">✓ Done</span>';statusText='Tried on';statusClass='status-used'}
      else if(status==='loading'){badge='<span class="frame-badge badge-load">⏳</span>';statusText='Processing...';statusClass='status-rec'}
      else if(status==='error'){badge='<span class="frame-badge badge-err">⚠ Retry</span>';statusText='Failed, tap to retry';statusClass='status-fail'}
      else if(isRec){badge='<span class="frame-badge badge-rec">REC</span>';statusText='Click to try on';statusClass='status-ok'}

      var match=isRec&&self.state.faceAnalysis?self.state.faceAnalysis.recommendations:null;
      var score='';
      if(match)for(var j=0;j<match.length;j++)
        if(match[j].frameId===f.id){score=match[j].score+'% match';break}

      card.innerHTML=
        '<div class="frame-thumb"><svg viewBox="0 0 100 60"><rect class="frame-lens" x="10" y="10" width="35" height="28" rx="8" fill="none" stroke="#475569" stroke-width="2.5"/><rect class="frame-lens" x="55" y="10" width="35" height="28" rx="8" fill="none" stroke="#475569" stroke-width="2.5"/><path d="M45 24 Q50 20 55 24" fill="none" stroke="#475569" stroke-width="2"/><line x1="10" y1="22" x2="4" y2="14" stroke="#475569" stroke-width="2"/><line x1="90" y1="22" x2="96" y2="14" stroke="#475569" stroke-width="2"/></svg></div>'+
        '<div class="frame-info"><div class="frame-name">'+f.name+'</div>'+
        '<div class="frame-details">'+[f.frameShape,f.frameMaterial,f.brand].filter(Boolean).join(' | ')+'</div>'+
        '<div class="frame-price">'+(f.retailPrice?'¥'+f.retailPrice:'')+'</div>'+
        '<div class="frame-match-score" style="color:'+(isRec?'#8b5cf6':'#475569')+'">'+score+'</div>'+
        '<div class="frame-status '+statusClass+'">'+statusText+'</div></div>'+badge;

      if(status!=='success'&&status!=='loading'){
        card.addEventListener('click',(function(fr){return function(){self.onFrameClick(fr)}})(f))
      }
      grid.appendChild(card)
    }
  },

  // ─── Click Frame → Submit Try-On ───
  onFrameClick: function(frame){
    if(this.state.submittedFrames[frame.id])return;
    if(!this.state.photoCaptured){alert('Please capture photo first');return}
    if(this.config.tryonQuota<=0){alert('Quota exhausted. Tap + to recharge.');return}
    this.state.submittedFrames[frame.id]='loading';
    this.renderFrames();this.submitTryon(frame);this.setStep(4)
  },

  submitTryon: function(frame){
    var self=this;
    fetch(this.API+'/tryon',{method:'POST',headers:{'Content-Type':'application/json'},
      body:JSON.stringify({deviceSn:self.config.deviceSn,frameId:frame.id,frameName:frame.name,
        frameImage:frame.image||'',userPhoto:self.state.photoCaptured,
        faceData:self.state.faceAnalysis?self.state.faceAnalysis.faceShape:''})})
    .then(function(r){return r.json()})
    .then(function(d){
      if(d.success&&d.resultImage){
        self.state.submittedFrames[frame.id]='success';
        if(d.quotaRemaining!==undefined){self.config.tryonQuota=d.quotaRemaining;self.updateQuota()}
        self.renderFrames();self.showResult(d.resultImage,frame);self.setStep(5)
      }else{
        self.state.submittedFrames[frame.id]='error';
        self.renderFrames();alert(d.message||'Try-on failed')
      }
    })
    .catch(function(){
      self.state.submittedFrames[frame.id]='error';
      self.renderFrames();alert('Network error, tap to retry')
    })
  },

  showResult: function(imgData,frame){
    D('result-image').src=imgData;
    D('result-frame-name').textContent=frame?frame.name+' | '+(frame.frameShape||'')+' | '+(frame.retailPrice?'¥'+frame.retailPrice:''):'';
    D('result-overlay').style.display='flex'
  },

  closeResult: function(){
    D('result-overlay').style.display='none';this.setStep(3);
    var nextId=null;
    for(var i=0;i<this.state.recommendedIds.length;i++)
      if(!this.state.submittedFrames[this.state.recommendedIds[i]]){nextId=this.state.recommendedIds[i];break}
    if(nextId){
      var cards=D('frameGrid').querySelectorAll('.frame-card');
      for(var j=0;j<cards.length;j++)
        if(parseInt(cards[j].querySelector('.frame-name')?.dataset?.id||'0')===nextId)
          cards[j].scrollIntoView({behavior:'smooth',block:'center'})
    }
  },

  recapture: function(){
    this.state.photoCaptured=null;this.state.submittedFrames={};
    this.state.faceAnalysis=null;this.state.recommendedIds=[];
    D('result-overlay').style.display='none';D('face-info').style.display='none';
    D('overlay').style.display='';D('btn-capture').style.display='';
    this.renderFrames();this.setStep(1)
  },

  // ─── Recharge ───
  recharge: function(){
    if(!this.config.deviceSn)return;
    var self=this;
    fetch(this.API+'/recharge',{method:'POST',headers:{'Content-Type':'application/json'},
      body:JSON.stringify({deviceSn:self.config.deviceSn,amount:500})})
    .then(function(r){return r.json()})
    .then(function(d){if(d.success){self.config.tryonQuota=d.balance;self.updateQuota();alert('+500 quota added. Balance: '+d.balance)}})
    .catch(function(){alert('Recharge failed')})
  },

  // ─── Heartbeat ───
  startHeartbeat: function(){
    var self=this;
    // 通过userAgent解析设备型号
    var ua = navigator.userAgent;
    var model = 'Unknown';
    var hardwareVersion = navigator.platform || 'unknown';
    
    // 解析华为设备
    if (/HUAWEI|HarmonyOS|HMSCore/i.test(ua)) {
      model = 'Huawei Device';
      // 尝试提取具体型号
      var modelMatch = ua.match(/;\s*([A-Z]{2,}-\w+)\s*\)/);
      if (modelMatch) {
        model = 'Huawei ' + modelMatch[1];
      }
    } else if (/Android/i.test(ua)) {
      model = 'Android Device';
      var androidMatch = ua.match(/;\s*([^;]+)\s+Build\//);
      if (androidMatch) {
        model = 'Android ' + androidMatch[1].trim();
      }
    } else if (/iPad|iPhone|iPod/i.test(ua)) {
      model = 'Apple ' + (ua.match(/iPad|iPhone|iPod/)[0]);
    } else if (/Windows/i.test(ua)) {
      model = 'Windows PC';
    } else if (/Mac/i.test(ua)) {
      model = 'Mac PC';
    } else if (/Linux/i.test(ua)) {
      model = 'Linux PC';
    }
    
    // 收集设备信息
    var deviceInfo = {
      deviceSn: self.config.deviceSn,
      model: model,
      hardwareVersion: hardwareVersion,
      softwareVersion: '1.0.0',
      deviceName: self.config.deviceName || ''
    };
    this.state.heartbeatTimer=setInterval(function(){
      fetch(self.API+'/heartbeat',{method:'POST',headers:{'Content-Type':'application/json'},
        body:JSON.stringify(deviceInfo)}).catch(function(){})
    },30000)
  },

  // ─── Disconnect ───
  logout: function(){
    if(this.state.heartbeatTimer){clearInterval(this.state.heartbeatTimer);this.state.heartbeatTimer=null}
    var v=D('video');if(v.srcObject)v.srcObject.getTracks().forEach(function(t){t.stop()});
    this.config={deviceSn:null,deviceKey:null,storeId:null,storeName:'',deviceName:'',tryonQuota:0};
    this.state={photoCaptured:null,frames:[],heartbeatTimer:null,faceAnalysis:null,recommendedIds:[],submittedFrames:{}};
    showPage('page-activate');D('deviceSn').value='';D('deviceKey').value=''
  },

  // ─── Step Indicator ───
  setStep: function(n){
    var steps=D('stepIndicator').querySelectorAll('.step');
    for(var i=0;i<steps.length;i++){
      steps[i].classList.remove('done','active');
      if(i+1<n)steps[i].classList.add('done');
      else if(i+1===n)steps[i].classList.add('active')
    }
  }
};

function D(id){return document.getElementById(id)}
function showPage(id){
  document.querySelectorAll('.page').forEach(function(p){p.classList.remove('active')});
  D(id).classList.add('active')
}
