#!/usr/bin/env python3
config_path = '/www/server/panel/vhost/nginx/lenscabin.com.conf'
with open(config_path, 'r') as f:
    content = f.read()

# 把 location /novnc/ 改成 location ^~ /novnc/
content = content.replace('location /novnc/ {', 'location ^~ /novnc/ {')

with open(config_path, 'w') as f:
    f.write(content)
print('OK')
