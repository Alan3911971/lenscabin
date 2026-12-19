import bcrypt, os, secrets, subprocess
USER = '_p3ladder'; PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()

def sql(q, quiet=False):
    r = subprocess.run(['mysql','--defaults-file=/root/.my.cnf','lenscabin_com','-e',q],
                       capture_output=True, text=True)
    if r.returncode: print('SQL_ERR', r.stderr[:200])
    if not quiet and r.stdout.strip(): print(r.stdout.strip())
    return r

sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) "
    "values ('%s','%s','SAAS_ADMIN','ACTIVE','P3 ladder temp',now(),now())" % (USER, H))

ck = '/root/p3lad_ck.txt'
r = subprocess.run(['curl','-s','-o','/dev/null','-w','%{http_code}','-c',ck,
                    '-H','Host: saas.lenscabin.com',
                    '-d','username=%s&password=%s' % (USER,PW),
                    'http://127.0.0.1:8089/admin/login'], capture_output=True, text=True)
print('LOGIN_HTTP', r.stdout.strip())

r = subprocess.run(['curl','-s','-b',ck,'-H','Host: saas.lenscabin.com',
                    'http://127.0.0.1:8089/admin/saas/config'], capture_output=True, text=True)
html = r.stdout
print('PAGE_LEN', len(html))
checks = {
  'HAS_LADDER_TITLE':  '主块候选梯队' in html,
  'HAS_CODE_45':       'Doubao-seedream-4.5' in html,
  'HAS_CODE_40':       'Doubao-seedream-4.0' in html,
  'HAS_CODE_5PRO':     'doubao-seedream-5.0-pro-0724' in html,
  'HAS_USABLE_BADGE':  'badge bg-success' in html,
  'HAS_CAND_KEY_ROWS': 'tryon.zy.cand1.key' in html and 'tryon.zy.cand3.key' in html,
  'NO_PLAIN_SK':       'sk-33sYh' not in html and 'sk-mKEH' not in html and 'sk-4rZ3' not in html,
  'HAS_JSON_EDITABLE': 'tryon.candidates.json' in html,
}
for k,v in checks.items(): print(k, v)

sql("delete from lc_user where username='%s'" % USER)
try: os.remove(ck)
except OSError: pass
print('DONE')
