import json
p = r'shared-memory.json'
with open(p, encoding='utf-8-sig') as f:
    d = json.load(f)
d.setdefault('merchant_backend_20260918', {})['login_entry_fix'] = (
    '2026-09-18: 主域名lenscabin.com/merchant登录页曾显示"Demo门店-旗舰店·门店后台"——'
    '根因是lc_store id=1(Demo门店-旗舰店) bind_domain绑定了lenscabin.com(早期测试遗留,作废配置)；'
    '已清除该绑定(先SELECT备份后UPDATE,AFTER=空)；'
    '现主域名登录页回退显示"LensCabin 商家管理"；'
    '商家后台正式入口仍是sj.lenscabin.com/merchant'
)
with open(p, 'w', encoding='utf-8') as f:
    json.dump(d, f, ensure_ascii=False, indent=2)
print('ok')
