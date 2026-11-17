import bcrypt
import os
import secrets
import subprocess

USER = '_p2save'
PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()

TEST_KEY = 'tryon.standby.block'
TEST_VAL = 'volc.tryon.ark'


def sql(q, quiet=False):
    r = subprocess.run(['mysql', '--defaults-file=/root/.my.cnf', 'lenscabin_com', '-e', q],
                       capture_output=True, text=True)
    if r.returncode:
        print('SQL_ERR', r.stderr[:200])
    if not quiet and r.stdout.strip():
        print(r.stdout.strip())
    return r


sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) "
    "values ('%s','%s','SAAS_ADMIN','ACTIVE','P2 save temp',now(),now())" % (USER, H))

ck = '/root/p2save_ck.txt'
r = subprocess.run(['curl', '-s', '-o', '/dev/null', '-w', '%{http_code}', '-c', ck,
                    '-H', 'Host: saas.lenscabin.com',
                    '-d', 'username=%s&password=%s' % (USER, PW),
                    'http://127.0.0.1:8089/admin/login'], capture_output=True, text=True)
print('LOGIN_HTTP', r.stdout.strip())

print('--- 保存前 ---')
sql("select if(count(*)=0,'ABSENT','PRESENT') from lc_saas_config where config_key='%s'" % TEST_KEY)

r = subprocess.run(['curl', '-s', '-o', '/dev/null', '-w', '%{http_code}', '-b', ck,
                    '-H', 'Host: saas.lenscabin.com',
                    '-d', 'config_%s=%s' % (TEST_KEY, TEST_VAL),
                    'http://127.0.0.1:8089/admin/saas/config/save'], capture_output=True, text=True)
print('SAVE_HTTP', r.stdout.strip())

print('--- 保存后（新建档证据：value + 策略登记的 description）---')
sql("select config_key, config_value, description from lc_saas_config where config_key='%s'" % TEST_KEY)

print('--- 删除测试行 ---')
sql("delete from lc_saas_config where config_key='%s' and config_value='%s'" % (TEST_KEY, TEST_VAL))
sql("select if(count(*)=0,'CLEANED','STILL_THERE') from lc_saas_config where config_key='%s'" % TEST_KEY)

sql("delete from lc_user where username='%s'" % USER)
try:
    os.remove(ck)
except OSError:
    pass
print('DONE')
