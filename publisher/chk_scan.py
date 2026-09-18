import subprocess, os
ps = ['快手','小红书','哔哩哔哩','头条号']
for p in ps:
    f = '/tmp/scan_bind/state_' + p
    print(p, ':', open(f).read().strip() if os.path.exists(f) else 'none')
print('---')
for lf in ['/tmp/scan_bind_ks.log','/tmp/scan_bind_xhs.log','/tmp/scan_bind_bl.log','/tmp/scan_bind_tt.log']:
    if os.path.exists(lf):
        for line in open(lf, encoding='utf-8', errors='ignore'):
            if 'notify_java resp' in line or 'SCAN_OK' in line or 'QR_READY' in line or 'ALREADY' in line:
                print(lf.split('_')[-1], ':', line.strip()[:120])
