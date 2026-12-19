# -*- coding: utf-8 -*-
"""生成「短信验证码窗口」静态预览页。

规矩 2：改完 UI 先出静态预览给用户确认，满意后才合并进正式模板。
这里不手写一份"长得像"的演示代码，而是**从正式模板里原样抽取真实函数**注入预览页，
保证用户看到的样式和点击行为就是即将上线的那一版。
"""
import io
import re

TPL = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'
OUT = 'preview_sms_code.html'

src = io.open(TPL, encoding='utf-8').read()


def grab(fn):
    """抓取一个完整函数（按顶层 function 声明 + 大括号配平）"""
    i = src.find('function %s(' % fn)
    if i < 0:
        raise SystemExit('函数未找到: %s' % fn)
    j = src.find('{', i)
    depth = 0
    k = j
    while k < len(src):
        if src[k] == '{':
            depth += 1
        elif src[k] == '}':
            depth -= 1
            if depth == 0:
                break
        k += 1
    return src[i:k + 1]


funcs = []
for f in ['dsEsc', 'dsScanPhase', 'dsShowScanModal', 'dsShowSmsBox',
          'dsSubmitSmsCode', 'dsResendSmsCode']:
    funcs.append(grab(f))
code = '\n\n'.join(funcs)

html = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>预览：扫码绑定 · 短信验证码窗口</title>
<style>
body{font-family:-apple-system,'Microsoft YaHei',sans-serif;background:#f4f4f5;margin:0;padding:24px;color:#18181b;}
.wrap{max-width:860px;margin:0 auto;}
h1{font-size:18px;margin:0 0 6px;}
.desc{font-size:13px;color:#52525b;line-height:1.8;margin-bottom:16px;background:#fff;border:1px solid #e4e4e7;border-radius:10px;padding:14px 16px;}
.desc b{color:#b45309;}
.btn{padding:7px 14px;border:1px solid #d4d4d8;background:#fff;border-radius:8px;font-size:13px;cursor:pointer;}
.btn-primary{background:#2563eb;border-color:#2563eb;color:#fff;}
.row{display:flex;gap:10px;flex-wrap:wrap;margin-bottom:14px;}
#toast{position:fixed;top:18px;left:50%;transform:translateX(-50%);background:#18181b;color:#fff;padding:10px 18px;border-radius:8px;font-size:13px;display:none;z-index:3000;}
code{background:#f4f4f5;padding:1px 5px;border-radius:4px;font-size:12px;}
</style>
</head>
<body>
<div class="wrap">
  <h1>预览：抖音多账号扫码绑定 · 短信验证码填写窗口</h1>
  <div class="desc">
    抖音风控时会弹「身份验证」，此时短信**已经发到手机**、页面上就是这个输入框 → 弹出下方黄色窗口直接收码 →
    用户填码点<b>「提交并登录」</b> → 服务端把码填进浏览器并点确认完成登录。<br>
    本页的弹窗与三个新函数全部<b>从正式模板 distribute.html 原样抽取</b>，看到的即上线版本。
    接口请求已被替换成本地模拟，不会打到生产。
  </div>
  <div class="row">
    <button class="btn" onclick="scene1()">① 普通扫码中（出二维码）</button>
    <button class="btn" onclick="scene2()">② 触发短信验证（188****8888）</button>
    <button class="btn" onclick="scene3()">③ 验证码错误需重填（RETRY）</button>
    <button class="btn" onclick="scene4()">④ 提交后等待登录</button>
    <button class="btn" onclick="scene5()">⑤ 位数不对被拒（填 12）</button>
  </div>
  <div class="desc" style="font-size:12px;">
    点开弹窗后可实际操作：填验证码 → 点「提交并登录」（按钮会禁用并显示"已提交，正在完成登录…"）、
    点「重新发送」（提示已请求重发）。模拟接口返回见页面顶部 toast。
  </div>
</div>
<div id="toast"></div>
<script>
/* ===== 以下为mock环境，正式模板里这些由页面自身提供 ===== */
var DS_PA_API = '/merchant/api/platform-accounts';
function showToast(msg){
  var t=document.getElementById('toast');
  t.textContent=msg;t.style.display='block';
  clearTimeout(window._tt);window._tt=setTimeout(function(){t.style.display='none';},2600);
}
/* 模拟后端：sms-code 校验 4~8 位数字，sms-resend 直接成功 */
/* 预览页专用：改成同步回调，便于 headless --dump-dom 一次性拿到执行结果（正式模板仍是异步） */
function dsPaApi(method,url,body,cb){
  {
    if(url.indexOf('/sms-code')>=0){
      var v=(body&&body.code||'').replace(/[^0-9]/g,'');
      if(v.length<4||v.length>8){ cb({success:false,message:'验证码应为 4~8 位数字'}); return; }
      showToast('[模拟] POST '+url+' → 已写入 sms_code_抖音__'+ (body.accountKey) +'.txt');
      cb({success:true,message:'验证码已提交，正在完成登录'});
    } else if(url.indexOf('/sms-resend')>=0){
      showToast('[模拟] POST '+url+' → 已写 sms_retry 标记');
      cb({success:true,message:'已请求重新发送验证码'});
    } else { cb({success:true}); }
  }
}
/* 正式模板里由 dsShowScanModal 末尾拉起的轮询，预览页不连后端，用空实现占位 */
function dsPollScan(code,name,qrUrl,accountKey){ /* no-op in preview */ }

/* ===== 以下函数原样取自 mod-merchant/src/main/resources/templates/merchant/ai/distribute.html ===== */
__CODE__

/* ===== 场景驱动 ===== */
function openModal(){
  dsShowScanModal('DOUYIN','抖音','/merchant/ai-files/qr/scan_demo.png','amv1demo001','城南门店号');
  var img=document.getElementById('dsScanImg');
  if(img){ img.removeAttribute('onerror'); img.style.display='block'; img.src='data:image/svg+xml;utf8,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="240" height="240"><rect width="240" height="240" fill="#fff"/><g fill="#18181b"><rect x="30" y="30" width="60" height="60"/><rect x="150" y="30" width="60" height="60"/><rect x="30" y="150" width="60" height="60"/><rect x="90" y="90" width="20" height="20"/><rect x="130" y="110" width="20" height="20"/><rect x="90" y="130" width="20" height="20"/></g><text x="120" y="225" font-size="12" text-anchor="middle" fill="#71717a">示意二维码</text></svg>'); }
}
function scene1(){ openModal(); var st=document.getElementById('dsScanState'); if(st) st.textContent='请用手机「抖音」App 扫码登录…'; }
function scene2(){ openModal(); dsShowSmsBox('188****8888'); var st=document.getElementById('dsScanState'); if(st) st.innerHTML='<span style="color:#b45309;font-weight:600;">请填写手机收到的验证码后提交</span>'; }
function scene3(){ openModal(); dsShowSmsBox('RETRY'); var st=document.getElementById('dsScanState'); if(st) st.innerHTML='<span style="color:#b45309;font-weight:600;">需要短信验证码，请在上方填写后提交</span>'; }
function scene4(){
  scene2();
  var inp=document.getElementById('dsSmsInput'); if(inp) inp.value='123456';
  dsSubmitSmsCode('DOUYIN','amv1demo001');
}
function scene5(){   /* 位数不对：后端应拒收并提示，不该把脏数据写进脚本要读的文件 */
  scene2();
  var inp=document.getElementById('dsSmsInput'); if(inp) inp.value='12';
  dsSubmitSmsCode('DOUYIN','amv1demo001');
}
/* 支持 #1/#2/#3/#4 直接进场景，便于 headless 自动化断言。
   直接立即执行而非挂在 window.onload：headless --dump-dom 可能在 load 事件前就取 DOM。 */
(function(){
 try{
  var h=(location.hash||'').replace('#','');
  if(h==='1') scene1(); else if(h==='3') scene3(); else if(h==='4') scene4(); else if(h==='5') scene5(); else scene2();
  /* 自检结果落进 DOM：浏览器守护进程不可用时，用 headless --dump-dom 也能拿到真实执行结果 */
  {
    var box=document.getElementById('dsSmsBox');
    var d=document.createElement('div'); d.id='__SELFTEST';
    d.textContent=JSON.stringify({
      boxVisible: !!box && getComputedStyle(box).display!=='none',
      tip: (document.getElementById('dsSmsTip')||{}).innerText||'',
      submitDisabled: !!(document.getElementById('dsSmsSubmit')||{}).disabled,
      submitText: (document.getElementById('dsSmsSubmit')||{}).textContent||'',
      msg: (document.getElementById('dsSmsMsg')||{}).innerText||'',
      state: (document.getElementById('dsScanState')||{}).innerText||'',
      qrHidden: (document.getElementById('dsScanImg')||{}).style==='undefined'?null:(document.getElementById('dsScanImg')||{}).style.display==='none'
    });
    document.body.appendChild(d);
    document.title='SELFTEST '+d.textContent;
  }
 }catch(e){ document.title='SELFTEST_ERR '+e.message; var x=document.createElement('div');x.id='__SELFTEST';x.textContent='ERR '+e.message;document.body.appendChild(x);}
})();
</script>
</body>
</html>
"""

html = html.replace('__CODE__', code)
io.open(OUT, 'w', encoding='utf-8').write(html)
print('WROTE', OUT, len(html), 'bytes')
