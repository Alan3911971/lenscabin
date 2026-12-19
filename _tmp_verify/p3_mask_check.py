import bcrypt, os, secrets, subprocess, re
USER = '_p3mask'; PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()
def sql(q, quiet=False):
    r = subprocess.run(['mysql','--defaults-file=/root/.my.cnf','lenscabin_com','-e',q],
                       capture_output=True, text=True)
    if not quiet and r.stdout.strip(): print(r.stdout.strip())
    return r
sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) "
    "values ('%s','%s','SAAS_ADMIN','ACTIVE','temp',now(),now())" % (USER, H), quiet=True)
ck = '/root/p3mask_ck.txt'
subprocess.run(['curl','-s','-o','/dev/null','-c',ck,'-H','Host: saas.lenscabin.com',
                '-d','username=%s&password=%s' % (USER,PW),
                'http://127.0.0.1:8089/admin/login'], capture_output=True)
r = subprocess.run(['curl','-s','-b',ck,'-H','Host: saas.lenscabin.com',
                    'http://127.0.0.1:8089/admin/saas/config'], capture_output=True, text=True)
html = r.stdout
for tag in ['sk-33sYh', 'sk-mKEH', 'sk-4rZ3']:
    n = html.count(tag)
    # 判定原文出现位置：必须是 hidden secret-raw（name=config_tryon.zy.candN.key 的 input）
    idx = html.find(tag)
    ctx = html[max(0,idx-160):idx+40] if idx>=0 else ''
    is_hidden_ctx = 'type="hidden"' in ctx and 'secret-raw' in ctx
    print(f'{tag}: count={n} only_in_hidden={is_hidden_ctx}')
print('VISIBLE_MASK_1:', '******Xp9pC' in html)
print('VISIBLE_MASK_2:', '******dOKm' in html or '******OKm' in html)
sql("delete from lc_user where username='%s'" % USER)
try: os.remove(ck)
except OSError: pass
print('DONE')
