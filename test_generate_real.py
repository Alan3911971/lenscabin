import paramiko, json

body = json.load(open(r'D:\workspace-java\lenscabin-platform\tryon_body_real.json', encoding='utf-8'))
payload = json.dumps(body)

key_path = r'C:\Users\Administrator\.ssh\lenscabin_5366_key'
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=key_path, timeout=30)

sftp = ssh.open_sftp()
with sftp.open('/tmp/tryon_body_real.json', 'w') as f:
    f.write(payload)
sftp.close()

cmd = "curl -s -m 150 -X POST 'http://localhost:8081/api/v1/tryon/studio/generate' -H 'Content-Type: application/json' -d @/tmp/tryon_body_real.json"
stdin, stdout, stderr = ssh.exec_command(cmd, timeout=160)
out = stdout.read().decode(errors='replace')
err = stderr.read().decode(errors='replace')
print("RESPONSE:", out[:1000])
if err.strip():
    print("STDERR:", err[:300])
ssh.close()
