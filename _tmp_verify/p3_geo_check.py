import bcrypt, os, secrets, subprocess
USER = '_p3geo'; PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()
def sql(q, quiet=True):
    return subprocess.run(['mysql','--defaults-file=/root/.my.cnf','lenscabin_com','-e',q], capture_output=True, text=True)
sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) values ('%s','%s','SAAS_ADMIN','ACTIVE','temp',now(),now())" % (USER, H))
ck = '/root/p3geo_ck.txt'
subprocess.run(['curl','-s','-o','/dev/null','-c',ck,'-H','Host: saas.lenscabin.com','-d','username=%s&password=%s'%(USER,PW),'http://127.0.0.1:8089/admin/login'], capture_output=True)
r = subprocess.run(['curl','-s','-b',ck,'-H','Host: saas.lenscabin.com','http://127.0.0.1:8089/admin/saas/config'], capture_output=True, text=True)
html = r.stdout
# geo 行是否已是密钥行：找 name=config_geo.provider.list 的 input 是否 type=hidden
idx = html.find('name="config_geo.provider.list"')
ctx = html[max(0,idx-200):idx+50] if idx>=0 else ''
print('GEO_INPUT_FOUND', idx>=0, '| is_hidden=', 'type="hidden"' in ctx, '| is_password=', 'type="password"' in ctx)
# geo 行附近是否有掩码显示
gidx = html.find('geo.provider.list')
seg = html[gidx:gidx+1500]
print('GEO_MASKED_DISPLAY:', '******' in seg[:1500])
sql("delete from lc_user where username='%s'" % USER)
try: os.remove(ck)
except OSError: pass
print('DONE')
