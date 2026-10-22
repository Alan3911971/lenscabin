# -*- coding: utf-8 -*-
import io

p = r"D:\workspace-java\lenscabin-platform\tryon_prod.html"
s = io.open(p, encoding="utf-8").read()

# 1. startTryon: 开头滚动到舞台 + 延迟锁定 body
old_start = """function startTryon(p,btn){
  if(!currentPhoto)return;
  btn.disabled=true;btn.textContent='\\u23f3 生成中...';
  showLoading('正在将眼镜佩戴到您的照片上，约需 5~20 秒...');
  showStatus('loading','AI 正在生成试戴效果，约需 20~60 秒，请勿关闭或切走页面...',true);
  document.body.style.overflow='hidden';"""

new_start = """function scrollToStage(){
  var st=document.querySelector('.ts-stage');
  if(!st)return;
  st.scrollIntoView({behavior:'smooth',block:'start'});
}
function startTryon(p,btn){
  if(!currentPhoto)return;
  btn.disabled=true;btn.textContent='\\u23f3 生成中...';
  scrollToStage();
  showLoading('正在将眼镜佩戴到您的照片上，约需 5~20 秒...');
  showStatus('loading','AI 正在生成试戴效果，约需 20~60 秒，请勿关闭或切走页面...',true);
  setTimeout(function(){document.body.style.overflow='hidden'},700);"""

assert old_start in s, "startTryon block NOT found"
s = s.replace(old_start, new_start)

# 2. directTryon: 开头滚动到舞台
old_direct = """function directTryon(pid){
  showLoading('正在将眼镜佩戴到您的照片上，约需 5~20 秒...');"""

new_direct = """function directTryon(pid){
  scrollToStage();
  showLoading('正在将眼镜佩戴到您的照片上，约需 5~20 秒...');"""

assert old_direct in s, "directTryon block NOT found"
s = s.replace(old_direct, new_direct)

io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("OK - scrollToStage added")
