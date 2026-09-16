import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

sftp = ssh.open_sftp()
print('Uploading admin.jar...')
sftp.put(r'D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar',
         '/opt/lenscabin/mod-admin.jar.new')
sftp.close()
print('Uploaded')

def run(cmd, timeout=30):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    print(f'>>> {cmd[:80]}...')
    if out.strip():
        print(out[-1500:])
    if err.strip():
        print(f'[stderr] {err[-500:]}')
    return out

run('cp /opt/lenscabin/mod-admin.jar /opt/lenscabin/mod-admin.jar.bak-$(date +%Y%m%d-%H%M%S)')
run('mv /opt/lenscabin/mod-admin.jar.new /opt/lenscabin/mod-admin.jar')
run("pkill -9 -f '[m]od-admin.jar'; sleep 2; echo KILLED")

ssh.close()
print('STAGE1_DONE')
