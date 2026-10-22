import re, os, subprocess
def check(path,label):
    t=open(path,'r',encoding='utf-8',errors='replace').read()
    blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
    out=[]
    for b in blocks:
        tp='_pc_audit/_t2.js'; open(tp,'w',encoding='utf-8').write(b)
        r=subprocess.run(['node','--check',tp],capture_output=True,text=True)
        os.remove(tp)
        out.append('ok' if r.returncode==0 else 'ERR')
    has_mobilecss = 'href="/css/mobile.css"' in t
    print('%-42s scripts=%s -> %s   mobile.css插入=%s' % (label, len(blocks), out, has_mobilecss))
    return t

A='_archived_templates/mod-site-frontend/site/'
check(A+'addresses.html','归档 addresses.html')
for n in ['index','products','cart','checkout','orders','member','login','profile','discover','tryon']:
    f=A+n+'.html'
    if os.path.exists(f): check(f,'归档 '+n+'.html')
print()
print('--- 线上对照 ---')
for n in ['addresses','index','products','cart','checkout','orders','member','login','profile','discover','tryon','after-sale','brand-story','new-launch','fission','fission-member','order','product','shop']:
    f='_pc_audit/'+n+'.html'
    if os.path.exists(f): check(f,'线上 '+n+'.html')
