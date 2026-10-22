# -*- coding: utf-8 -*-
import io

p = r"D:\workspace-java\lenscabin-platform\tryon_prod.html"
s = io.open(p, encoding="utf-8").read()

# ---------- 1. CSS 替换 ----------
old_css = """.ts-loading-overlay{position:absolute;inset:0;background:rgba(250,248,244,.92);backdrop-filter:blur(6px);display:none;flex-direction:column;align-items:center;justify-content:center;z-index:50;gap:20px;animation:fadeIn .3s ease}
.ts-loading-overlay.show{display:flex}
.ts-loading-overlay .ring{width:64px;height:64px;border:4px solid rgba(200,169,106,.22);border-top-color:#e6c87c;border-radius:50%;animation:spin .8s linear infinite}
.ts-loading-overlay .ring2{width:48px;height:48px;border:2.5px solid transparent;border-bottom-color:#d4af37;border-radius:50%;animation:spin 1.2s linear infinite reverse;position:absolute;top:8px;left:8px}
.ts-loading-overlay .ring-wrap{position:relative;width:64px;height:64px}
.ts-loading-overlay .title{font-family:"Playfair Display",serif;font-size:22px;font-weight:600;color:var(--ink);letter-spacing:-.01em}
.ts-loading-overlay .sub{font-size:13px;color:var(--ink-3);letter-spacing:.04em;line-height:1.6;text-align:center;max-width:260px}
.ts-loading-overlay .dots{display:flex;gap:6px}
.ts-loading-overlay .dots span{width:8px;height:8px;border-radius:50%;background:var(--gilt);animation:bounce 1.4s ease-in-out infinite}
.ts-loading-overlay .dots span:nth-child(2){animation-delay:.2s}
.ts-loading-overlay .dots span:nth-child(3){animation-delay:.4s}"""

new_css = """.ts-loading-overlay{position:absolute;inset:0;background:#f4f4f6;display:none;flex-direction:column;align-items:center;justify-content:center;z-index:50;gap:20px;overflow:hidden;animation:fadeIn .3s ease}
.ts-loading-overlay.show{display:flex}
.ts-loading-overlay .ts-lb{position:absolute;inset:-12%;background-size:cover;background-position:center;filter:blur(28px) saturate(1.1) brightness(1.04);transform:scale(1);animation:lbBreath 7s ease-in-out infinite alternate}
@keyframes lbBreath{from{transform:scale(1)}to{transform:scale(1.09)}}
.ts-loading-overlay .ts-lb::after{content:"";position:absolute;inset:0;background:radial-gradient(ellipse at center,rgba(255,255,255,.18),rgba(244,244,246,.62) 68%,#eef0f3 100%)}
.ts-loading-overlay .ts-lv{position:absolute;inset:0;background:linear-gradient(180deg,rgba(250,250,252,.35),rgba(244,244,246,.88) 55%,#eef0f3)}
.ts-loading-overlay .ring{width:64px;height:64px;border:4px solid rgba(120,120,140,.16);border-top-color:#d4af37;border-radius:50%;animation:spin .8s linear infinite;box-shadow:0 0 22px rgba(212,175,55,.35)}
.ts-loading-overlay .ring2{width:48px;height:48px;border:2.5px solid transparent;border-bottom-color:#c8a95a;border-radius:50%;animation:spin 1.2s linear infinite reverse;position:absolute;top:8px;left:8px}
.ts-loading-overlay .ring-wrap{position:relative;width:64px;height:64px;animation:ringPulse 1.6s ease-in-out infinite}
@keyframes ringPulse{0%,100%{transform:scale(1)}50%{transform:scale(1.12)}}
.ts-loading-overlay .title{font-family:"Playfair Display",serif;font-size:22px;font-weight:600;color:#1c1c22;letter-spacing:.02em;background:linear-gradient(90deg,#1c1c22 20%,#b8860b 50%,#1c1c22 80%);background-size:200% 100%;-webkit-background-clip:text;background-clip:text;-webkit-text-fill-color:transparent;animation:titleShimmer 2.4s linear infinite}
@keyframes titleShimmer{to{background-position:-200% 0}}
.ts-loading-overlay .sub{font-size:13px;color:#6b6b76;letter-spacing:.04em;line-height:1.6;text-align:center;max-width:280px;animation:subFade 1.2s ease-in-out infinite alternate}
@keyframes subFade{from{opacity:.75}to{opacity:1}}
.ts-loading-overlay .dots{display:flex;gap:7px}
.ts-loading-overlay .dots span{width:8px;height:8px;border-radius:50%;background:#c9c9d1;animation:bounce 1.3s ease-in-out infinite}
.ts-loading-overlay .dots span:nth-child(2){background:#e6c87c;animation-delay:.18s}
.ts-loading-overlay .dots span:nth-child(3){animation-delay:.36s}
.ts-loading-overlay .ts-ltip{position:absolute;bottom:26px;left:0;right:0;text-align:center;font-size:12px;color:#8a8a94;letter-spacing:.05em;padding:0 24px;animation:subFade 1.6s ease-in-out infinite alternate}"""

assert old_css in s, "CSS block NOT found"
s = s.replace(old_css, new_css)

# ---------- 2. HTML 替换 ----------
old_html = """      <div class="ts-loading-overlay" id="loadingOverlay">
        <div class="ring-wrap"><div class="ring"></div><div class="ring2"></div></div>
        <div class="title">AI 正在试戴</div>
        <div class="sub" id="loadingSub">正在将眼镜佩戴到您的照片上，请稍候...</div>
        <div class="dots"><span></span><span></span><span></span></div>
      </div>"""

new_html = """      <div class="ts-loading-overlay" id="loadingOverlay">
        <div class="ts-lb" id="loadingBg"></div>
        <div class="ts-lv"></div>
        <div class="ring-wrap"><div class="ring"></div><div class="ring2"></div></div>
        <div class="title">AI 正在试戴</div>
        <div class="sub" id="loadingSub">正在将眼镜佩戴到您的照片上，约需 5~20 秒...</div>
        <div class="dots"><span></span><span></span><span></span></div>
        <div class="ts-ltip">AI 正在生成试戴效果，约需 20~60 秒，请勿关闭或切走页面...</div>
      </div>"""

assert old_html in s, "HTML block NOT found"
s = s.replace(old_html, new_html)

# ---------- 3. JS showLoading 设置背景 ----------
old_js = """function showLoading(msg){
  var ov=$('loadingOverlay');
  if(msg && $('loadingSub')) $('loadingSub').textContent=msg;
  if(ov) ov.className='ts-loading-overlay show';
}"""

new_js = """function showLoading(msg){
  var ov=$('loadingOverlay');
  if(msg && $('loadingSub')) $('loadingSub').textContent=msg;
  var lb=$('loadingBg');
  if(lb){
    if(currentPhoto){lb.style.backgroundImage='url('+currentPhoto+')';lb.style.display='block';}
    else{lb.style.backgroundImage='none';lb.style.display='none';}
  }
  if(ov) ov.className='ts-loading-overlay show';
}"""

assert old_js in s, "JS block NOT found"
s = s.replace(old_js, new_js)

io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("OK - CSS/HTML/JS replaced")
