# -*- coding: utf-8 -*-
"""门店后台业务闭环缺陷 - 线上抽查审计（只读）"""
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def run(cmd, t=60):
    i, o, e = ssh.exec_command(cmd, timeout=t)
    try:
        out = o.read().decode('utf-8', 'replace')
    except Exception:
        out = '(timeout)'
    print('>>>', cmd[:80])
    print(out.strip()[:3000])
    print()

M = "mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "

# 1. 双扣流水：近14天 各来源消耗量
run(M + "\"SELECT store_id, source, COUNT(*) cnt, DATE(created_at) d FROM lc_quota_consumption WHERE created_at >= NOW() - INTERVAL 14 DAY GROUP BY store_id, source, DATE(created_at) ORDER BY d DESC, store_id LIMIT 25;\"")

# 2. 双扣实证：同一 store 同一 created_at 出现 >=2 种 source
run(M + "\"SELECT store_id, created_at, COUNT(DISTINCT source) src_cnt, GROUP_CONCAT(DISTINCT source) srcs, COUNT(*) rows_cnt FROM lc_quota_consumption WHERE created_at >= NOW() - INTERVAL 14 DAY GROUP BY store_id, created_at HAVING src_cnt > 1 ORDER BY created_at DESC LIMIT 10;\"")

# 3. 充值记录：门店充值单
run(M + "\"SELECT id, store_id, factory_id, quota_type, tryon_amount, total_amount, payment_status, payment_method, remark, created_at FROM lc_store_quota_purchase ORDER BY id DESC LIMIT 10;\"")

# 4. 订单双表
run(M + "\"SELECT 'lc_order_total' k, COUNT(*) v FROM lc_order UNION ALL SELECT 'lc_spectacle_order_total', COUNT(*) FROM lc_spectacle_order UNION ALL SELECT 'lc_order_paid', COUNT(*) FROM lc_order WHERE status='PAID' UNION ALL SELECT 'lc_spectacle_paid', COUNT(*) FROM lc_spectacle_order WHERE status='PAID' UNION ALL SELECT 'lc_order_no_has_spectacle', COUNT(DISTINCT o.order_no) FROM lc_order o JOIN lc_spectacle_order so ON o.order_no=so.order_no;\"")

# 5. 支付流水最近5条
run(M + "\"SELECT id, order_id, out_trade_no, platform, amount, status, transaction_id, paid_at FROM lc_payment_record ORDER BY id DESC LIMIT 6;\"")

ssh.close()
print("OK")
