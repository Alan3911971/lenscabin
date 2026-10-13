import re, os, subprocess, sys
D = r'D:/workspace-java/lenscabin-platform/mod-merchant/src/main/resources/templates/merchant/ai'
NODE = r'C:/Users/Administrator/.workbuddy/binaries/node/versions/22.22.2-6/node.exe'
files = ['geo-frag.html','geo-overview.html','geo-diagnose.html','geo-questions.html','geo-sources.html',
         'geo-knowledge.html','geo-inspect.html','geo-leads.html','monitor.html']
tmp = r'D:/workspace-java/lenscabin-platform/_geo/_js'
os.makedirs(tmp, exist_ok=True)
bad = 0
for f in files:
    p = os.path.join(D, f)
    src = open(p, encoding='utf-8').read()
    scripts = re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', src, re.S)
    joined = '\n;\n'.join(scripts)
    # 裸 [[ 检查（排除合法 /*[[...]]*/ 内联）
    naked = len(re.findall(r'(?<!/\*)\[\[', src))
    jf = os.path.join(tmp, f.replace('.html', '.js'))
    open(jf, 'w', encoding='utf-8').write(joined)
    r = subprocess.run([NODE, '--check', jf], capture_output=True, text=True)
    ok = (r.returncode == 0)
    if not ok or naked:
        bad += 1
    print(f'{f:24s} scripts={len(scripts):2d} naked[[={naked} js={"OK" if ok else "FAIL"}')
    if not ok:
        print('   ', r.stderr.strip().splitlines()[:3])
print('BAD=', bad)
