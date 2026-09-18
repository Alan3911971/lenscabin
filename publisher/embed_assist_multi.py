# -*- coding: utf-8 -*-
"""批量嵌入 AI 助手浮窗（\\n 正确转义版）"""
import io

def build_widget(agent_type, title, welcome, placeholder):
    return f'''
<!-- ===== {title}（浮窗） ===== -->
<style>
#aibFab{{position:fixed;right:24px;bottom:24px;z-index:1050;width:56px;height:56px;border-radius:50%;background:linear-gradient(135deg,#6366f1,#8b5cf6);color:#fff;border:none;box-shadow:0 4px 16px rgba(99,102,241,.45);font-size:22px;cursor:pointer;display:flex;align-items:center;justify-content:center;}}
#aibFab:hover{{transform:scale(1.06);}}
#aibPanel{{position:fixed;right:24px;bottom:92px;z-index:1050;width:400px;max-width:calc(100vw - 32px);height:540px;max-height:calc(100vh - 150px);background:#fff;border-radius:16px;box-shadow:0 12px 40px rgba(0,0,0,.2);display:none;flex-direction:column;overflow:hidden;}}
#aibPanel.open{{display:flex;}}
.aib-head{{padding:12px 16px;background:linear-gradient(135deg,#6366f1,#8b5cf6);color:#fff;font-weight:600;display:flex;justify-content:space-between;align-items:center;font-size:14px;}}
.aib-msgs{{flex:1;overflow-y:auto;padding:12px;background:#f8f9fb;}}
.aib-msg{{margin-bottom:10px;display:flex;flex-direction:column;}}
.aib-msg.user{{align-items:flex-end;}}
.aib-msg .bubble{{max-width:84%;padding:8px 12px;border-radius:12px;font-size:13px;line-height:1.55;white-space:pre-wrap;word-break:break-word;}}
.aib-msg.user .bubble{{background:#6366f1;color:#fff;border-bottom-right-radius:4px;}}
.aib-msg.bot .bubble{{background:#fff;color:#1a1b1c;border:1px solid #e5e7eb;border-bottom-left-radius:4px;}}
.aib-msg .img{{max-width:180px;border-radius:8px;margin-top:4px;border:1px solid #e5e7eb;}}
.aib-input{{display:flex;gap:8px;padding:10px;border-top:1px solid #eef0f3;background:#fff;align-items:flex-end;}}
.aib-input textarea{{flex:1;border:1px solid #e5e7eb;border-radius:8px;padding:8px 10px;font-size:13px;resize:none;height:38px;line-height:1.4;}}
.aib-input button{{border:none;border-radius:8px;padding:8px 12px;font-size:13px;cursor:pointer;white-space:nowrap;}}
.aib-send{{background:#6366f1;color:#fff;}}
.aib-up{{background:#f3f4f6;color:#374151;}}
.aib-draft{{background:#fffbeb;border:1px solid #fde68a;border-radius:10px;padding:10px 12px;margin:8px 0;font-size:12.5px;}}
.aib-draft h6{{margin:0 0 6px;color:#92400e;font-size:13px;}}
.aib-go-btn{{background:#f59e0b;color:#fff;border:none;border-radius:8px;padding:7px 14px;font-size:12.5px;cursor:pointer;margin-top:8px;width:100%;font-weight:600;}}
.aib-go-btn:hover{{background:#d97706;}}
.aib-loading{{display:inline-flex;align-items:center;gap:6px;color:#6b7280;font-size:12.5px;}}
.aib-loading .sp{{width:14px;height:14px;border:2px solid #e5e7eb;border-top-color:#6366f1;border-radius:50%;animation:aibSpin .8s linear infinite;}}
@keyframes aibSpin{{to{{transform:rotate(360deg);}}}}
</style>
<button id="aibFab" title="{title}"><i class="fas fa-robot"></i></button>
<div id="aibPanel">
  <div class="aib-head"><span><i class="fas fa-robot me-1"></i>{title}</span><button type="button" onclick="aibToggle(false)" style="background:none;border:none;color:#fff;font-size:18px;cursor:pointer;line-height:1;">&times;</button></div>
  <div class="aib-msgs" id="aibMsgs"></div>
  <div class="aib-input">
    <button type="button" class="aib-up" onclick="document.getElementById('aibFile').click()" title="上传图片"><i class="fas fa-image"></i></button>
    <textarea id="aibInput" placeholder="{placeholder}" onkeydown="if(event.key==='Enter'&&!event.shiftKey){{event.preventDefault();aibSend();}}"></textarea>
    <button type="button" class="aib-send" onclick="aibSend()"><i class="fas fa-paper-plane"></i></button>
    <input type="file" id="aibFile" accept="image/*" style="display:none;" onchange="aibFileChosen(this)">
  </div>
</div>
<script>
var aibDraftData = null;
function aibToggle(open){{
  var p = document.getElementById('aibPanel');
  if(open){{ p.classList.add('open'); document.getElementById('aibInput').focus(); }}
  else p.classList.remove('open');
}}
document.getElementById('aibFab').addEventListener('click', function(){{
  var p = document.getElementById('aibPanel');
  if(p.classList.contains('open')){{ p.classList.remove('open'); return; }}
  aibToggle(true);
  if(document.querySelectorAll('#aibMsgs .aib-msg').length === 0){{
    aibMsg('bot', '{welcome}');
  }}
}});
function aibMsg(role, html){{
  var box = document.getElementById('aibMsgs');
  var div = document.createElement('div');
  div.className = 'aib-msg ' + role;
  div.innerHTML = '<div class="bubble">' + html + '</div>';
  box.appendChild(div);
  box.scrollTop = box.scrollHeight;
  return div;
}}
function aibLoading(){{ return aibMsg('bot','<span class="aib-loading"><span class="sp"></span> AI 思考中…</span>'); }}
function aibFileChosen(input){{
  var f = input.files[0]; if(!f) return;
  var fd = new FormData(); fd.append('file', f);
  aibMsg('user','<img class="img" src="' + URL.createObjectURL(f) + '">');
  var loading = aibLoading();
  fetch('/merchant/api/ai/upload', {{method:'POST', body:fd}}).then(function(r){{return r.json();}}).then(function(d){{
    if(d.success){{ aibCall('', [d.data.url]); }}
    else{{ loading.remove(); aibMsg('bot','上传失败：' + d.message); }}
  }}).catch(function(e){{ loading.remove(); aibMsg('bot','上传异常，请重试'); }});
  input.value = '';
}}
function aibSend(){{
  var input = document.getElementById('aibInput');
  var text = input.value.trim();
  if(!text) return;
  input.value = '';
  aibMsg('user', text.replace(/</g,'&lt;'));
  aibCall(text, []);
}}
function aibCall(text, imageUrls){{
  var loading = aibLoading();
  var body = {{agentType:'{agent_type}', userInput:text, imageUrls:imageUrls||[]}};
  fetch('/merchant/api/ai/chat', {{method:'POST', headers:{{'Content-Type':'application/json'}}, body:JSON.stringify(body)}}).then(function(r){{return r.json();}}).then(function(res){{
    loading.remove();
    if(!res.success){{ aibMsg('bot','出错了：' + (res.message||res.errorMessage||'未知错误')); return; }}
    var html = (res.message||'').replace(/</g,'&lt;').replace(/\\n/g,'<br>');
    aibMsg('bot', html);
    if(res.draftType && res.draftId){{
      aibMsg('bot', '<div class="aib-draft"><h6><i class="fas fa-file-invoice me-1"></i>已生成草稿 #' + res.draftId + '</h6><div>可到「数字员工中心 → AI 草稿箱」查看并审核。</div><button type="button" class="aib-go-btn" onclick="window.location.href=&quot;/merchant/ai/drafts&quot;"><i class="fas fa-external-link-alt me-1"></i>去草稿箱处理</button></div>');
    }}
    if(res.suggestions && res.suggestions.length){{
      aibMsg('bot', res.suggestions.map(function(x){{return '• ' + x;}}).join('<br>'));
    }}
  }}).catch(function(e){{ loading.remove(); aibMsg('bot','网络异常，请重试'); }});
}}
</script>
'''

TARGETS = [
    (r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\products.html',
     'PRODUCT_IMPORT', 'AI 商品录入助手',
     '你好，我是 AI 商品录入助手 📦\\n\\n你可以：\\n1. 上传商品图片（镜架/镜片/包装），我自动识别品牌、型号、颜色、材质、规格\\n2. 输入商品文字描述，我整理成上架信息\\n\\n我会生成批量上架草稿，你审核确认后再上架。',
     '输入商品描述，或上传商品图片，AI 自动录入…'),
    (r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\inventory-overview.html',
     'WAREHOUSE', 'AI 仓管助手',
     '你好，我是 AI 仓管助手 📦\\n\\n我可以帮你：\\n1. 生成入库/出库/调拨/盘点草稿\\n2. 上传单据照片，AI 识别商品明细\\n3. 库存异常提醒与盘点建议\\n\\n我会生成仓库业务草稿，你审核后生效。',
     '输入入库/出库/盘点指令，或上传单据照片…'),
    (r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\comments.html',
     'CUSTOMER_SERVICE', 'AI 客服助手',
     '你好，我是 AI 客服助手 💬\\n\\n我可以帮你：\\n1. 处理差评：分析原因、生成回复话术\\n2. 退款/赔付申请：生成补偿草稿\\n3. 售后咨询：常见问题智能问答\\n4. bug 反馈：生成工单\\n\\n我先出方案，你确认后执行。',
     '输入售后问题/差评内容/退款诉求…'),
]

for path, agent_type, title, welcome, placeholder in TARGETS:
    s = io.open(path, encoding='utf-8').read()
    if 'aibFab' in s:
        print('SKIP(already):', path)
        continue
    if '</body>' not in s:
        print('NO_BODY:', path)
        continue
    w = build_widget(agent_type, title, welcome, placeholder)
    s = s.replace('</body>', w + '\n</body>', 1)
    io.open(path, 'w', encoding='utf-8', newline='').write(s)
    print('EMBEDDED:', path, '|', title)
