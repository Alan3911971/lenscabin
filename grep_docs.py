import paramiko

client = paramiko.SSHClient()
client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
client.connect('192.168.31.228', port=22, username='alan', password='Su001912', timeout=20)

cmds = [
    'grep -n -E "商品库|推荐|眼镜" /volume1/Download/workspace-java/规矩文档.txt 2>/dev/null | head -15',
    'grep -n -E "商品库|frame|glasses|推荐" /volume1/Download/workspace-java/踩坑日志.txt 2>/dev/null | head -15',
]
for c in cmds:
    stdin, stdout, stderr = client.exec_command(c, timeout=30)
    print('=== CMD ===')
    print(stdout.read().decode().strip()[:1200])
    e = stderr.read().decode().strip()
    if e:
        print('ERR:', e[:200])
client.close()
