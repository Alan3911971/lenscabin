#!/bin/bash
echo '=== nginx -> 8089 local chain ==='
for i in 1 2 3 4 5; do
  curl -s -o /dev/null -w "  nginx->8089 try$i: %{http_code} %{time_total}s\n" http://127.0.0.1:8089/admin/login
done
echo '=== nginx access log tail (admin) ==='
tail -30 /www/wwwlogs/saas.lenscabin.com.log 2>/dev/null | grep -E 'admin/login| 504 | 502 ' | tail -10
echo '=== nginx error log ==='
tail -20 /www/wwwlogs/nginx_error.log 2>/dev/null | tail -10
echo '=== nginx worker connections ==='
nginx -T 2>/dev/null | grep -E 'worker_connections|worker_processes' | head -3
echo '=== upstream timeout config ==='
nginx -T 2>/dev/null | grep -E 'proxy_read_timeout|proxy_connect_timeout|proxy_send_timeout' | head -6
