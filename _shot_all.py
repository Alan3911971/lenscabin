# -*- coding: utf-8 -*-
"""生成「三 Tab 同时可见」的本地截图页（仅预览校验用）"""
import io

SRC = r'D:\workspace-java\lenscabin-platform\_preview_src.html'
OUT = r'D:\workspace-java\lenscabin-platform\_shot_all.html'
TABS = ['workbench', 'platform', 'pipeline', 'drafts']

s = io.open(SRC, encoding='utf-8').read()
for t in TABS:
    old = 'id="tab-%s"' % t
    s = s.replace(old + ' style="display:none;"', old + ' style="display:block;"', 1)

inject = """<script>
setTimeout(function(){
  ['workbench','platform','pipeline','drafts'].forEach(function(t){
    var e = document.getElementById('tab-' + t);
    if (e) e.style.display = 'block';
  });
  try { if (typeof loadPipeline === 'function') loadPipeline(); } catch(e) {}
  try { if (typeof loadPlatforms === 'function') loadPlatforms(); } catch(e) {}
}, 400);
</script>
"""
s = s.replace('</body>', inject + '</body>', 1)
io.open(OUT, 'w', encoding='utf-8').write(s)
print('written', OUT, len(s))
