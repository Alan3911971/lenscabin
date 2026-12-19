import pymysql

# 连接生产数据库
conn = pymysql.connect(
    host='121.229.160.2',
    port=3306,
    user='lenscabin_com',
    password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}',
    database='lenscabin_com',
    charset='utf8mb4'
)

cursor = conn.cursor()

# 查询火山账号表
print("=== 查询火山账号表 ===")
try:
    cursor.execute("SELECT * FROM lc_volc_account")
    columns = [desc[0] for desc in cursor.description]
    print("字段:", columns)
    rows = cursor.fetchall()
    print(f"共 {len(rows)} 条记录")
    for row in rows:
        print("-" * 50)
        for col, val in zip(columns, row):
            if col in ['secret_key', 'ark_api_key'] and val:
                val = val[:10] + "..." if len(val) > 10 else "***"
            print(f"  {col}: {val}")
except Exception as e:
    print(f"查询失败: {e}")

# 查询SaasConfig表中的火山配置
print("\n=== 查询SaasConfig表中的火山配置 ===")
try:
    cursor.execute("SELECT config_key, config_value FROM lc_saas_config WHERE config_key LIKE '%huoshan%' OR config_key LIKE '%volc%' OR config_key LIKE '%ark%'")
    rows = cursor.fetchall()
    print(f"共 {len(rows)} 条记录")
    for row in rows:
        val = row[1]
        if val and len(val) > 50:
            val = val[:50] + "..."
        print(f"  {row[0]}: {val}")
except Exception as e:
    print(f"查询失败: {e}")

cursor.close()
conn.close()
