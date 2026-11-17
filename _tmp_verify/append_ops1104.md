
## 十、本机构建与发版（2026-11-04 22:00 落地）

构建不再借生产机 `/tmp`，本机一次 `mvn` 出包（规矩 286）。

```
JDK    D:\devtools\jdk-17.0.20.1+1        （Temurin 17.0.20.1，生产 javap 为 17.0.18）
Maven  D:\devtools\apache-maven-3.9.16
镜像   ~/.m2/settings.xml → https://maven.aliyun.com/repository/public （官方源实测仅 0.2MB/s）
```

```bash
export JAVA_HOME="D:/devtools/jdk-17.0.20.1+1"
export PATH="/d/devtools/apache-maven-3.9.16/bin:$JAVA_HOME/bin:$PATH"
mvn -Pprod -DskipTests -pl mod-merchant -am package          # 首次 ~5.5 分钟
mvn -o -q -Pprod -DskipTests -pl mod-merchant -am package    # 离线增量 ~40 秒
# 产物：mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar（fat jar ~97MB）
```

**发版 5 步（2026-11-04 实操版）**

1. 门禁：`CHANGE_TYPE=java SERVICE=lenscabin-merchant SSH_HOST=lenscabin SSH_KEY="$HOME/.ssh/lenscabin_5366_key_recovered" SSH_KEY_FP_EXPECT="SHA256:LJ0h9ZGq6Bcges6cJopu0g6lfeRhXMEWgzUs7z8u1/E" bash scripts/pre-deploy-verify.sh` → 必须 `FAIL=0`。
2. 等价性：`python _tools/compare_prod_bytecode.py --prod <线上类目录> --local <模块 classes> --only-real`
   → 只允许「有意改动」；仅生产有必须为 0（规矩 285）。
3. 传包：`ssh lenscabin "cat > /tmp/mod-merchant-<日期>.jar" < mod-merchant/target/*.jar`
   （**不能加 `-n`**，`-n` 会把 stdin 指到 /dev/null，传上去是 0 字节）→ 远端 `sha256sum` 与本地对账。
4. 备份 + 落位：`cp mod-merchant.jar backup/mod-merchant.jar.bak-$(date +%Y%m%d-%H%M%S)` → `cp /tmp/新包 mod-merchant.jar`。
5. 重启与验收：`systemctl stop/start lenscabin-merchant`；看 `Started MerchantApplication`、
   `NRestarts=0`、`ss -tlnp | grep :8090`、`GET /merchant/login` 200、重启后 `spring.log` ERROR 0。

**回滚**：`cp backup/mod-merchant.jar.bak-<时间戳> /opt/lenscabin/mod-merchant.jar && systemctl restart lenscabin-merchant`。

**已知坑**：`ssh -n` 传文件会得到 0 字节；`grep -a` 读日志（日志含二进制控制符）；
日志里历史 ERROR 会一直躺在 `spring.log` 里，判断「本次是否有新错误」要看时间戳不要看条数。
