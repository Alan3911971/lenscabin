#!/usr/bin/env python3
config_path = '/www/server/panel/vhost/nginx/sj.lenscabin.com.conf'
with open(config_path, 'r') as f:
    content = f.read()

# 把 proxy_set_header Connection "upgrade"; 改成动态的
content = content.replace('proxy_set_header Connection "upgrade";', 'proxy_set_header Connection $http_connection;')

with open(config_path, 'w') as f:
    f.write(content)
print('OK')
