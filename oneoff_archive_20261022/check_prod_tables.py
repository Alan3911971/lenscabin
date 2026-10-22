import paramiko

client = paramiko.SSHClient()
client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
client.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=20)

sql = r'''SELECT id, name, type, product_category, LEFT(main_image,50) AS img, spec_json FROM lc_merchant_product WHERE status='ACTIVE' AND (type='FRAME' OR product_category='镜框') LIMIT 7;
'''
remote_cmd = "cat > /tmp/q2.sql && mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q2.sql"
stdin, stdout, stderr = client.exec_command(remote_cmd, timeout=60)
stdin.write(sql)
stdin.channel.shutdown_write()
out = stdout.read().decode('utf-8', 'replace')[:3000]
print(out)
e = stderr.read().decode('utf-8', 'replace')
if e:
    print('ERR:', e[:500])
client.close()
