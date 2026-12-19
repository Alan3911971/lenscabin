import re,os
D='_pc_audit'
for fn in sorted(os.listdir(D)):
    if not fn.endswith('.html'): continue
    t=open(os.path.join(D,fn),'r',encoding='utf-8',errors='replace').read()
    if 'updateCartBadge' not in t: continue
    ls=t.splitlines()
    common_line=[i+1 for i,l in enumerate(ls) if 'lenscabin-common' in l]
    call_line=[i+1 for i,l in enumerate(ls) if 'updateCartBadge' in l]
    print('%-18s common.js引用行=%s  调用行=%s' % (fn[:-5], common_line, call_line))
    for cl in call_line:
        # 找该调用所属的 script 开标签行（向上找最近 <script）
        start=None
        for i in range(cl-1,-1,-1):
            if '<script' in ls[i]:
                start=i+1; break
        inline_src = 'src=' not in ls[start-1]
        indent=len(ls[cl-1])-len(ls[cl-1].lstrip())
        print('     调用@L%-4d 所属script@L%-4d %s 缩进=%d  %s'
              % (cl, start, 'inline' if inline_src else 'external', indent, ls[cl-1].strip()[:90]))
        if common_line and cl < common_line[0]:
            print('       >>> 在 common.js 之前调用 → 会 undefined')
    print()
