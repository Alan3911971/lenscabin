import bcrypt
import os
import secrets
import subprocess

USER = '_p2verify'
PW = secrets.token_urlsafe(12)
H = bcrypt.hashpw(PW.encode(), bcrypt.gensalt(rounds=10)).decode()


def sql(q):
    r = subprocess.run(['mysql', '--defaults-file=/root/.my.cnf', 'lenscabin_com', '-e', q],
                       capture_output=True, text=True)
    if r.returncode:
        print('SQL_ERR', r.stderr[:200])
    return r


sql("delete from lc_user where username='%s'" % USER)
sql("insert into lc_user (username,password,role,status,real_name,created_at,updated_at) "
    "values ('%s','%s','SAAS_ADMIN','ACTIVE','P2 verify temp',now(),now())" % (USER, H))

ck = '/root/p2ck.txt'
r = subprocess.run(['curl', '-s', '-o', '/dev/null', '-w', '%{http_code}', '-c', ck,
                    '-H', 'Host: saas.lenscabin.com',
                    '-d', 'username=%s&password=%s' % (USER, PW),
                    'http://127.0.0.1:8089/admin/login'], capture_output=True, text=True)
print('LOGIN_HTTP', r.stdout.strip())

r = subprocess.run(['curl', '-s', '-b', ck, '-H', 'Host: saas.lenscabin.com',
                    '-o', '/root/p2cfg.html', '-w', '%{http_code}',
                    'http://127.0.0.1:8089/admin/saas/config'], capture_output=True, text=True)
print('CONFIG_HTTP', r.stdout.strip())

html = open('/root/p2cfg.html', encoding='utf-8', errors='replace').read()
print('LEN', len(html))
for k in ['试戴主备治理', '备块门禁', '降级与回主参数', '未初始化', '运行时状态不在此页',
          '火山 ARK 静态凭证', 'tryon.standby.enabled', 'volc.tryon.ark.enabled',
          'tryon.standby.faildownThreshold', 'internal.api.token']:
    print('HAS_%s = %s' % (k, k in html))
print('OCC_standby_enabled =', html.count('tryon.standby.enabled'))

sql("delete from lc_user where username='%s'" % USER)
for f in (ck, '/root/p2cfg.html'):
    try:
        os.remove(f)
    except OSError:
        pass
print('CLEANED')
