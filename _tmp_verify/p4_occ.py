import bcrypt, os, secrets, subprocess
USER = '_p4oc'; PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()
def sql(q, quiet=True):
    return subprocess.run(['mysql','--defaults-file=/root/.my.cnf','lenscabin_com','-e',q],
                          capture_output=True, text=True)
sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) values ('%s','%s','SAAS_ADMIN','ACTIVE','temp',now(),now())" % (USER, H))
ck = '/root/p4oc_ck.txt'
subprocess.run(['curl','-s','-o','/dev/null','-c',ck,'-H','Host: saas.lenscabin.com',
                '-d','username=%s&password=%s'%(USER,PW),'http://127.0.0.1:8089/admin/login'], capture_output=True)
r = subprocess.run(['curl','-s','-b',ck,'-H','Host: saas.lenscabin.com',
                    'http://127.0.0.1:8089/admin/saas/config'], capture_output=True, text=True)
html = r.stdout
start = 0
for i in range(html.count('sk-33sYh')):
    idx = html.find('sk-33sYh', start)
    print('=== occ', i+1, '===')
    print(html[max(0,idx-260):idx+80].replace('\n', ' '))
    start = idx + 1
sql("delete from lc_user where username='%s'" % USER)
try: os.remove(ck)
except OSError: pass
