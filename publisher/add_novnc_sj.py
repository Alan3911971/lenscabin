#!/usr/bin/env python3
config_path = '/www/server/panel/vhost/nginx/sj.lenscabin.com.conf'
with open(config_path, 'r') as f:
    content = f.read()

novnc_block = '''    location ^~ /novnc/ {
        proxy_pass http://127.0.0.1:6080/;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_read_timeout 86400;
    }
'''

if '/novnc/' not in content:
    content = content.replace('    location / {', novnc_block + '    location / {', 1)
    with open(config_path, 'w') as f:
        f.write(content)
    print('Added novnc proxy to sj.lenscabin.com.conf')
else:
    print('Already exists')
