import bcrypt, os, secrets, subprocess
USER = '_p4qwen'; PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()
def sql(q, quiet=True):
    return subprocess.run(['mysql','--defaults-file=/root/.my.cnf','lenscabin_com','-e',q],
                          capture_output=True, text=True)
sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) values ('%s','%s','SAAS_ADMIN','ACTIVE','temp',now(),now())" % (USER, H))
ck = '/root/p4_ck.txt'
subprocess.run(['curl','-s','-o','/dev/null','-c',ck,'-H','Host: saas.lenscabin.com',
                '-d','username=%s&password=%s'%(USER,PW),'http://127.0.0.1:8089/admin/login'], capture_output=True)
r = subprocess.run(['curl','-s','-b',ck,'-H','Host: saas.lenscabin.com',
                    'http://127.0.0.1:8089/admin/saas/config'], capture_output=True, text=True)
html = r.stdout
print('PAGE_LEN', len(html))
for k, v in {
  'HAS_PROTO_COL':   '>协议<' in html,
  'HAS_ARK_BADGE':   '>ark<' in html,
  'HAS_QWEN_CHAT':   'qwen_chat' in html,
  'HAS_QWEN_CODE':   'qwen-image-2.0-pro' in html,
  'HAS_QWEN_EXCL':   'verified=false（未实测）' in html,
  'HAS_RANK4':       '>4</td>' in html,
  'NO_PLAIN_SK':     'sk-33sYh' not in html and 'sk-mKEH' not in html and 'sk-4rZ3' not in html,
}.items():
    print(k, v)
sql("delete from lc_user where username='%s'" % USER)
try: os.remove(ck)
except OSError: pass
print('DONE')
