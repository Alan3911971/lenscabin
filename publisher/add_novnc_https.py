#!/usr/bin/env python3
config_path = '/www/server/panel/vhost/nginx/sj.lenscabin.com.conf'
with open(config_path, 'r') as f:
    lines = f.readlines()

# 找第二个 server 块（HTTPS）里的 location / { }，在它前面加 /novnc/
# 第二个 location / { } 在第 38 行（索引 37）
# 第一个在第 20 行（索引 19）
novnc_block = '''    location ^~ /novnc/ {
        proxy_pass http://127.0.0.1:6080/;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_read_timeout 86400;
    }
'''

# 找第二个 location / { }（HTTPS 块里的）
count = 0
insert_idx = -1
for i, line in enumerate(lines):
    if 'location / {' in line and 'location /novnc/' not in line:
        count += 1
        if count == 2:
            insert_idx = i
            break

if insert_idx > 0:
    lines.insert(insert_idx, novnc_block + '\n')
    with open(config_path, 'w') as f:
        f.writelines(lines)
    print('Added novnc to HTTPS block at line', insert_idx + 1)
else:
    print('Not found')
