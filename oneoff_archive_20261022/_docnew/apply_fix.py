# -*- coding: utf-8 -*-
import json, paramiko

# ---- 1. 构造 layout_config 合法 JSON ----
layout_config = {
    "styleCategories": [
        {"id": 1, "name": "光学镜架", "image": "https://lenscabin.com/uploads/categories/cat_optical.jpg", "sort": 1},
        {"id": 2, "name": "太阳镜", "image": "https://lenscabin.com/uploads/categories/cat_sunglass.jpg", "sort": 2},
        {"id": 3, "name": "蓝光防护", "image": "https://lenscabin.com/uploads/categories/cat_blue.jpg", "sort": 3},
        {"id": 4, "name": "儿童眼镜", "image": "https://lenscabin.com/uploads/categories/cat_kids.jpg", "sort": 4}
    ],
    "showHot": True,
    "showNew": True,
    "showRecommend": True,
    "banners": [
        {"id": 1, "image": "https://lenscabin.com/uploads/banners/banner1.jpg", "title": "大海与眼镜", "desc": "夏日海边，时尚随行"},
        {"id": 2, "image": "https://lenscabin.com/uploads/banners/banner2.jpg", "title": "书本与眼镜", "desc": "知识视界，清晰可见"},
        {"id": 3, "image": "https://lenscabin.com/uploads/banners/banner3.jpg", "title": "AI智能试戴", "desc": "足不出户，体验百变风格"},
        {"id": 4, "image": "https://lenscabin.com/uploads/banners/banner4.jpg", "title": "专业验光", "desc": "专业验光师一对一服务"},
        {"id": 5, "image": "https://lenscabin.com/uploads/banners/banner5.jpg", "title": "品质保障", "desc": "正品保障，售后无忧"},
        {"id": 6, "image": "https://lenscabin.com/uploads/banners/banner6.jpg", "title": "新用户专享", "desc": "首单享8折，免费镜片升级"}
    ],
    "brands": ["Ray-Ban", "Oakley", "Prada", "Gucci", "Dior",
               "Gentle Monster", "Warby Parker", "Moscot", "Lindberg", "Mykita"],
    # features 含 emoji，layout_config 列字符集非 utf8mb4 写不进去；前端有内置兜底，故不写入
    "reviews": [
        {"name": "陈小雅", "initial": "陈", "product": "Classic Round",
         "text": "AI试戴功能太方便了！试了好几款最后选了个完全没想到的风格，收到实物比预览效果还要好。"},
        {"name": "张明远", "initial": "张", "product": "Blue Light Shield",
         "text": "第二次在LensCabin买了，品质一如既往的好。这次选了蓝光防护镜，办公一整天眼睛舒服多了。"},
        {"name": "李安妮", "initial": "李", "product": "Aviator Sunglasses",
         "text": "从下单到收到货不到48小时，包装非常精美，还有手写感谢卡。这个体验比线下配镜还要好。"}
    ]
}
layout_json = json.dumps(layout_config, ensure_ascii=False)

sql = """USE lenscabin_com;
-- 商品图替换：unsplash -> 站内图（仅当当前仍是 unsplash 时才更新）
UPDATE lc_merchant_product SET main_image='/uploads/round_229.jpg', images='["https://lenscabin.com/uploads/round_229.jpg"]', updated_at=NOW() WHERE id=1 AND main_image LIKE '%unsplash%';
UPDATE lc_merchant_product SET main_image='/uploads/cat_226.jpg', images='["https://lenscabin.com/uploads/cat_226.jpg"]', updated_at=NOW() WHERE id=4 AND main_image LIKE '%unsplash%';
UPDATE lc_merchant_product SET main_image='/uploads/pilot_rayban.jpg', images='["https://lenscabin.com/uploads/pilot_rayban.jpg"]', updated_at=NOW() WHERE id=7 AND main_image LIKE '%unsplash%';
UPDATE lc_merchant_product SET main_image='/uploads/half_mykita.jpg', images='["https://lenscabin.com/uploads/half_mykita.jpg"]', updated_at=NOW() WHERE id=14 AND main_image LIKE '%unsplash%';
-- 装修配置补全为合法 JSON（含运营内容 + 三个模块开关全开）
UPDATE lc_store_decoration SET layout_config='__LAYOUT_JSON__', home_modules='{"banner":true,"categories":true,"recommend":true,"hot":true,"new":true}', updated_at=NOW() WHERE id=1 AND store_id=1;
"""
sql = sql.replace('__LAYOUT_JSON__', layout_json.replace("'", "''"))

# 本地写 SQL 文件
sql_path = r'D:\workspace-java\lenscabin-platform\_docnew\fix_audit_20260925.sql'
with open(sql_path, 'w', encoding='utf-8') as f:
    f.write(sql)
print('SQL file written, length:', len(sql))

# ---- 2. SFTP 上传并执行 ----
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
remote = '/tmp/fix_audit_20260925.sql'
sftp.put(sql_path, remote)
sftp.close()

i, o, e = ssh.exec_command('mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < ' + remote + ' 2>&1', timeout=60)
out = o.read().decode('utf-8', 'replace')
err = e.read().decode('utf-8', 'replace')
print('EXEC stdout:', out.strip()[:500])
print('EXEC stderr:', err.strip()[:500])
ssh.close()
print('DONE')
