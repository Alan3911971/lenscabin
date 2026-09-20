import json
p = r'shared-memory.json'
with open(p, encoding='utf-8-sig') as f:
    d = json.load(f)
sub = d.get('merchant_backend_20260918', {})
if 'login_entry_fix' in sub:
    sub['login_entry_fix'] = (
        '2026-09-18: 曾尝试清除lc_store id=1(Demo门店-旗舰店)对lenscabin.com的bind_domain以消除登录页Demo门店字样——'
        '用户要求撤销,已100%恢复原值(bind_domain=lenscabin.com,登录页显示"Demo门店-旗舰店 · 门店后台"不变)；'
        '期间sj.lenscabin.com根路径500与此改动无关:根因是23:43另一会话覆盖服务器jar,运行中旧进程(23:33启动)读到不一致文件致NoClassDefFoundError,'
        '23:45 systemd重启加载新jar后恢复正常(302->/merchant/login)；商家后台正式入口仍为sj.lenscabin.com/merchant'
    )
else:
    sub['login_entry_fix'] = '2026-09-18 见采坑日志P90(登录页绑定改动已恢复+jar覆盖致500排查)'
with open(p, 'w', encoding='utf-8') as f:
    json.dump(d, f, ensure_ascii=False, indent=2)
print('ok')
