import re
D='_pc_audit'
for name in ['addresses','brand-story','new-launch']:
    t=open(D+'/'+name+'.html','r',encoding='utf-8',errors='replace').read()
    blocks=re.findall(r'<script(?![^>]*\ssrc=)[^>]*>(.*?)</script>', t, flags=re.S)
    b=blocks[0]
    ls=b.splitlines()
    print('='*70); print('###',name,'lines:',len(ls))
    # 找含可疑模式的行：裸中文标识符、中文冒号、引号不匹配
    for i,l in enumerate(ls,1):
        s=l.strip()
        flag=[]
        if re.search(r'[一-鿿]', s):
            # 判断该中文是否在引号内/注释外的裸用法很难，先看伴随信号
            if re.search(r':\s*[一-鿿]+\s*[,;}]', s) and '"' not in s.split(':')[0][-3:]:
                flag.append('裸中文值')
        if '：' in s and s.count('：')>0 and '?' in s: flag.append('三元+中文冒号')
        if s.count('"')%2==1: flag.append('双引号奇数')
        if s.count("'")%2==1: flag.append('单引号奇数')
        if flag:
            print('  L%-3d %s' % (i, ','.join(flag)))
            print('       %s' % s[:220])
