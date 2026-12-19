import re, os, subprocess
D='_pc_audit'
for name in ['addresses','after-sale','brand-story','new-launch']:
    t=open(os.path.join(D,name+'.html'),'r',encoding='utf-8',errors='replace').read()
    blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
    print('='*70); print('###',name,' script blocks:',len(blocks))
    for i,b in enumerate(blocks):
        tp=os.path.join(D,'_t.js'); open(tp,'w',encoding='utf-8').write(b)
        r=subprocess.run(['node','--check',tp],capture_output=True,text=True)
        os.remove(tp)
        if r.returncode!=0:
            lines=[l for l in r.stderr.strip().splitlines() if l.strip()]
            for l in lines[:6]: print('   ',l.strip()[:200])
