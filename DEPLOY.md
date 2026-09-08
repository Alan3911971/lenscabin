# LensCabin 部署文档 (v10.0 - 全链路 Java)

## 一、环境要求

| 组件 | 版本 | 端口 |
|------|------|------|
| JDK | 17 (OpenJDK LTS) | - |
| Maven | 3.9+ | - |
| MySQL | 8.0+(兼容 5.7) | 3306 |
| Nginx | 宝塔/OpenResty | 80/443 |
| Node.js | 22+ (NAS side) | - |

## 二、生产服务器 121.229.160.2

### 服务目录结构

```
/opt/lenscabin/
├── mod-site-frontend.jar    (8080 消费者商城)
├── mod-site-api.jar         (8081 REST API)
├── mod-admin.jar            (8089 SaaS管理+门店后台)
├── mod-merchant.jar         (8090 商家后台)
├── config/
│   ├── application-prod.yml          (商城/公网)
│   ├── application-admin-prod.yml    (后台)
│   └── application-factory-prod.yml  (商家)
├── logs/
│   ├── frontend.log
│   ├── api.log
│   ├── admin.log
│   └── merchant.log
├── service.sh               (启动脚本)
└── start-services.sh
```

### 启动脚本

```bash
# 启动所有服务
bash /opt/lenscabin/start-services.sh all

# 单独启动
bash /opt/lenscabin/start-services.sh frontend
bash /opt/lenscabin/start-services.sh api
bash /opt/lenscabin/start-services.sh admin
bash /opt/lenscabin/start-services.sh merchant

# 停止
bash /opt/lenscabin/service.sh stop
```

### 服务启动命令

```bash
export JAVA_OPTS="-Xms256m -Xmx768m -Dserver.address=127.0.0.1 -Dspring.profiles.active=prod"

# 商城
nohup java $JAVA_OPTS -jar /opt/lenscabin/mod-site-frontend.jar \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml \
  > /opt/lenscabin/logs/frontend.log 2>&1 &

# API
nohup java $JAVA_OPTS -jar /opt/lenscabin/mod-site-api.jar \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml \
  > /opt/lenscabin/logs/api.log 2>&1 &

# 后台
nohup java $JAVA_OPTS -jar /opt/lenscabin/mod-admin.jar \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml \
  > /opt/lenscabin/logs/admin.log 2>&1 &

# 商家
nohup java $JAVA_OPTS -jar /opt/lenscabin/mod-merchant.jar \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml \
  > /opt/lenscabin/logs/merchant.log 2>&1 &
```

## 三、构建部署流程

### 1. 在 NAS 构建

```bash
cd /volume1/Download/workspace-java/lenscabin-platform
mvn clean package -DskipTests -Pprod

# 输出在 mod-*/target/*.jar
ls -lh mod-site-frontend/target/*.jar
```

### 2. 传输到生产

```bash
# 单文件传输(避免长管道卡)
scp -P 5366 mod-site-frontend/target/mod-site-frontend-1.0.0.jar root@121.229.160.2:/opt/lenscabin/mod-site-frontend.jar
```

### 3. 重启服务

```bash
# 停止
pkill -f mod-site-frontend.jar
sleep 3

# 启动
cd /opt/lenscabin
nohup java -Xms256m -Xmx768m -Dserver.address=127.0.0.1 -Dspring.profiles.active=prod \
  -jar mod-site-frontend.jar \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml \
  > logs/frontend.log 2>&1 &
```

### 4. 验证

```bash
# 4 个端口
curl -sk -o /dev/null -w "%{http_code}" http://127.0.0.1:8080/  # 200
curl -sk -o /dev/null -w "%{http_code}" http://127.0.0.1:8081/api/v1/products  # 200
curl -sk -o /dev/null -w "%{http_code}" http://127.0.0.1:8089/admin/login  # 200
curl -sk -o /dev/null -w "%{http_code}" http://127.0.0.1:8090/merchant/login  # 200

# 域名
curl -sk -o /dev/null -w "%{http_code}" https://lenscabin.com/admin/login
```

## 四、Nginx 配置

### /www/server/panel/vhost/nginx/lenscabin.com.conf

```nginx
server {
    listen 80;
    server_name lenscabin.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl http2;
    server_name lenscabin.com;
    
    ssl_certificate /www/server/panel/vhost/cert/lenscabin.com/fullchain.pem;
    ssl_certificate_key /www/server/panel/vhost/cert/lenscabin.com/privkey.pem;
    
    # 消费者商城
    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        client_max_body_size 20M;
    }
    
    # API
    location /api/ {
        proxy_pass http://127.0.0.1:8081;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_http_version 1.1;
        client_max_body_size 20M;
    }
    
    # 后台
    location /admin/ {
        proxy_pass http://127.0.0.1:8089;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_http_version 1.1;
        client_max_body_size 20M;
    }
    
    # 商家后台
    location /merchant/ {
        proxy_pass http://127.0.0.1:8090;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_http_version 1.1;
        client_max_body_size 20M;
    }
}
```

### 重载配置

```bash
nginx -t  # 验证配置
nginx -s reload  # 无中断重载
```

## 五、数据库迁移

### 完整 Schema

```bash
mysql -u root -p lenscabin_com < lenscabin-platform/db/schema-mysql.sql
```

### 增量迁移(对比当前)

```bash
# 导出当前结构
mysqldump -u root -p --no-data lenscabin_com > current_schema.sql

# 对比
diff current_schema.sql lenscabin-platform/db/schema-mysql.sql
```

## 六、关键注意事项

### 1. 生产绑 127.0.0.1 (规矩#26)
所有 4 个服务必须 bind 127.0.0.1,禁止对外暴露

### 2. -Pprod 编译 (规矩#27)
必须用 `-Pprod` 打包,否则 mysql 驱动不进 JAR

### 3. nginx 配置用 base64 传 (规矩#28)
禁止 heredoc,nginx 变量会被 shell 展开

### 4. 部署前 wc -c 校验 (规矩#78)
`wc -c mod-admin.jar` 应该是真实的 JAR 大小,不能是 0

### 5. systemd 优先 (规矩#35)
部署前 `systemctl list-units | grep lenscabin`,如有先停

## 七、回滚方案

```bash
# 备份当前 JAR
cp /opt/lenscabin/mod-admin.jar /opt/lenscabin/mod-admin.jar.bak.$(date +%Y%m%d)

# 部署新 JAR
scp ... /opt/lenscabin/mod-admin.jar

# 出问题回滚
cp /opt/lenscabin/mod-admin.jar.bak.20260730 /opt/lenscabin/mod-admin.jar
pkill -f mod-admin.jar
nohup java ... &
```

## 八、监控

```bash
# 4 服务状态
ps aux | grep mod-*.jar | grep -v grep

# 端口监听
ss -tlnp | grep -E '8080|8081|8089|8090'

# 实时日志
tail -f /opt/lenscabin/logs/admin.log

# nginx 状态
systemctl status nginx
```

## 九、常见问题排查

| 现象 | 原因 | 修复 |
|------|------|------|
| 502 Bad Gateway | Java 服务没启动 | pkill + nohup 重启 |
| 404 admin/admin.css | JAR 内静态资源 0 字节 | Python zipfile 修复 |
| 500 SQL error | application-prod.yml 密码错 | 改密码 |
| 域名访问 502 | nginx 反代配置错 | nginx -t + reload |
| 性能慢 | 没指定 -Xmx | export JAVA_OPTS="-Xmx768m" |

## 十、运维命令行速查

```bash
# 查进程
ps aux | grep java

# 查端口
ss -tlnp | grep 808

# 查日志
tail -100 /opt/lenscabin/logs/admin.log

# 强制重启
pkill -9 -f mod-admin.jar
cd /opt/lenscabin
nohup java -Xms256m -Xmx768m -Dserver.address=127.0.0.1 -Dspring.profiles.active=prod \
  -jar mod-admin.jar --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml \
  > logs/admin.log 2>&1 &

# 查数据库
mysql -u root -p lenscabin_com -e "SELECT COUNT(*) FROM lc_spectacle_order"

# 查 nginx
nginx -t && nginx -s reload
```

标注:
- v10.0 - 2026-07-30 - 全链路 Java 部署
- 上一版: v9.0 - 老 PHP+Java 混合部署
