import re, os, subprocess, json, sys
D='_pc_audit'
res=[]
for fn in sorted(os.listdir(D)):
    if not fn.endswith('.html'): continue
    p=os.path.join(D,fn)
    t=open(p,'r',encoding='utf-8',errors='replace').read()
    # 内联 script（无 src）
    blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
    bad=[]
    for i,b in enumerate(blocks):
        tp=os.path.join(D,'_tmp_%s_%d.js'%(fn[:-5],i))
        open(tp,'w',encoding='utf-8').write(b)
        r=subprocess.run(['node','--check',tp],capture_output=True,text=True)
        if r.returncode!=0:
            first=r.stderr.strip().splitlines()
            bad.append(first[-1][:120] if first else 'unknown')
        os.remove(tp)
    # 结构性检查：title 标签
    tm=re.search(r'<title[^>]{0,20}>(.*?)</title>', t, flags=re.S)
    title_bad = False
    if not tm:
        # 尝试容错抓 <title...任何东西...</title>
        tm2=re.search(r'<title(.*?)</title>', t, flags=re.S)
        title_bad = True
        rawtm = (tm2.group(1)[:40] if tm2 else 'NO_TITLE')
    else:
        rawtm = tm.group(1)[:40]
    # 检查 script 标签未闭合数量
    op=len(re.findall(r'<script(?![^>]*\ssrc=)',t)); cl=len(re.findall(r'</script>',t))
    res.append({'page':fn[:-5],'scripts':len(blocks),'js_error':bad,'title':rawtm,'title_struct_bad':title_bad,'script_tags':(op,cl)})

print('%-16s %-6s %-8s %s' % ('PAGE','JS','STRUCT','DETAIL'))
print('-'*100)
for r in res:
    detail = ''
    if r['js_error']: detail = 'JS: '+r['js_error'][0]
    ok = (not r['js_error'])
    print('%-16s %-6s %-8s %s' % (r['page'], 'ERR' if r['js_error'] else 'ok', 'BAD' if r['title_struct_bad'] else 'ok', detail))
    if r['title_struct_bad']:
        print('%-16s title=%r' % ('', r['title']))
json.dump(res, open(os.path.join(D,'_scan.json'),'w',encoding='utf-8'), ensure_ascii=False, indent=1)
