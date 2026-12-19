import subprocess
ssh = r"C:\Windows\System32\OpenSSH\ssh.exe"
key = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
remote = "root@121.229.160.2"
script = r'''
curl -s -o /dev/null -w "HTTP:%{http_code}\n" http://127.0.0.1:8089/admin/volc-accounts/providers
echo "---DB---"
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -N -e "SELECT config_key, LEFT(config_value,80) FROM lc_saas_config WHERE config_key LIKE 'geo.provider%';"
'''
cmd = [ssh, "-i", key, "-p", "5366", "-o", "StrictHostKeyChecking=no", remote, script]
r = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
print(r.stdout)
print(r.stderr)