import bcrypt, os, secrets, subprocess
USER = '_p4at'; PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()
def sql(q, quiet=True):
    return subprocess.run(['mysql','--defaults-file=/root/.my.cnf','lenscabin_com','-e',q],
                          capture_output=True, text=True)
sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) values ('%s','%s','SAAS_ADMIN','ACTIVE','temp',now(),now())" % (USER, H))
ck = '/root/p4at_ck.txt'
subprocess.run(['curl','-s','-o','/dev/null','-c',ck,'-H','Host: saas.lenscabin.com',
                '-d','username=%s&password=%s'%(USER,PW),'http://127.0.0.1:8089/admin/login'], capture_output=True)
r = subprocess.run(['curl','-s','-b',ck,'-H','Host: saas.lenscabin.com',
                    'http://127.0.0.1:8089/admin/saas/config'], capture_output=True, text=True)
html = r.stdout
# 找到所有 input 标签，逐个解析属性归属
import re
occ = [m.start() for m in re.finditer('sk-33sYh', html)]
inputs = [(m.start(), m.end()) for m in re.finditer(r'<input[^>]*>', html, re.S)]
for i, pos in enumerate(occ):
    owner = None
    for s, e in inputs:
        if s <= pos <= e:
            tag = html[s:e]
            hidden = 'type="hidden"' in tag
            secret = 'secret-raw' in tag
            name = re.search(r'name="([^"]+)"', tag)
            owner = (name.group(1) if name else '?') + f' hidden={hidden} secret-raw={secret}'
            break
    print(f'occ{i+1} @ {pos}: inside_input={owner is not None} [{owner}]')
sql("delete from lc_user where username='%s'" % USER)
try: os.remove(ck)
except OSError: pass
