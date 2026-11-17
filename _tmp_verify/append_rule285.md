
【规矩 285】「生产 vs 本地」的比对基线只能是线上 jar 本体；同名不同内容的类必须下钻到方法级字节码
  · 反面教材（坑 #202）：拿「服务器 /tmp 构建出来的新包」当生产基线，两次构建同源同缺，
    比对必然全过，结果 git 里 `upload()` 还退化成「只支持图片 20MB」，一旦发版 App 录像/录音开单全断。
  · 基线要求：先从生产机 `sha256sum` 记录线上 jar，再整包取回（或取回 `BOOT-INF/classes` + 解出的嵌套 jar）；
    本地构建物**永远不能**充当生产侧。
  · 验收分两层，缺一不可：
      ① 条目级 CRC（规矩 282）：仅生产有 = 0，同名不同内容条目清单写进发版记录；
      ② 方法级等价：对 ①里「同名不同内容」的每个 `.class` 跑
         `python _tools/compare_prod_bytecode.py --prod <线上类目录> --local <本地 classes>`，
         只有归一化后指令序列一致的才算等价；差 1-2 条也要能说出「差在哪、为何等价」。
  · 工具会消掉的噪声：指令偏移、常量池索引、`ldc/ldc_w`、跳转目标、方法声明顺序、行尾（LF/CRLF）。
    **不消**的差异就是逻辑差异，不许口头带过。
  · 恢复生产代码时照生产写法写（`kind.equals("video")` 不要改成 `"video".equals(kind)`），
    自作聪明会让等价性比对永远差 1-2 条指令，下一个人还得重判一遍。

【规矩 286】本机构建链路固化：JDK17 + Maven 3.9.16 均已落地 D 盘，禁止再借生产机 /tmp 构建
  · JDK：`D:\devtools\jdk-17.0.20.1+1`（Temurin 17.0.20.1，与生产 `javap 17.0.18` 同大版本，
    字节码可比；换 JDK 大版本会改变 codegen，等价性比对会整体失真）。
  · Maven：`D:\devtools\apache-maven-3.9.16`；`~/.m2/settings.xml` 配阿里云镜像（`maven.aliyun.com/repository/public`，
    实测单文件 11MB/s，官方源仅 0.2MB/s）。
  · 标准命令（在仓库根）：
      export JAVA_HOME="D:/devtools/jdk-17.0.20.1+1"
      export PATH="/d/devtools/apache-maven-3.9.16/bin:$JAVA_HOME/bin:$PATH"
      mvn -Pprod -DskipTests -pl mod-merchant -am package        # 首次 ~5.5 分钟（含依赖下载）
      mvn -o -q -Pprod -DskipTests -pl mod-merchant -am package  # 之后离线增量 ~40 秒
  · `mod-merchant` 是 fat jar（~97MB），构建产物路径
    `mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar`；`javap` 取 `D:/devtools/jdk-17.0.20.1+1/bin/javap`。
  · 生产机 `javap` 是 17.0.18，本机 17.0.20 —— 小版本差异不影响等价性判定（已实测：除 1 条 codegen 外全同）；
    若某天出现大面积「只差偏移/宽度」，先怀疑 JDK 大版本不一致，而不是代码被改坏。
