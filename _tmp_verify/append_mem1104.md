
## 22:30 生产对齐收口（坑 #202 / 规矩 285-286）

- **本机构建链路**：Maven 3.9.16 → `D:\devtools\apache-maven-3.9.16`（`~/.m2/settings.xml` 阿里云镜像），
  JDK 复用 `D:\devtools\jdk-17.0.20.1+1`。首建 5m24s，离线增量 ~40s。**不再借生产机 /tmp 构建。**
- **★ 推翻上一轮结论**：坑 #201 的「条目级 CRC 620=620 全过」是假等价——基线取的是服务器 /tmp 构建物，
  两次构建同源同缺。换成「生产机取回的线上 jar」当基线 + 下钻方法级后，git 仍丢 3 处：
  `upload()`（视频/语音 + `kind` 全无，只剩图片 20MB）、`draftByIdOf()`（`draftData.draftId`/字符串 id 不支持）、
  `nz()`（整方法缺失，null/"null" 未清洗）。已按生产写法补回并重建验证。
- **发版**：门禁 8 节全 PASS；备份 `bak-20261104-220841`（=46707b8b）；22:09 上线 `47018ce0…`；
  启动 12.975s、NRestarts=0、登录页 200、AI 接口 401（映射在）、重启后 ERROR 0。
- **工具沉淀**：`_tools/compare_prod_bytecode.py`（条目 CRC + 方法级归一化等价）、`_tools/diff_method.py`（单方法定位）。
  归一化要消的噪声：指令偏移 / 常量池 #N / ldc·ldc_w / 跳转目标 / 方法声明顺序 / LF-CRLF。
- **踩过的操作坑**：① `ssh -n` 会把 stdin 指到 /dev/null，用来传文件必得 0 字节；
  ② bash 双引号里的反引号会被当命令替换，写文档要用文件方式追加，别用 `python -c` 内联长文本。
- **遗留**：NAS 推送失败（`alan@192.168.31.228` publickey denied，换机后本机只剩 lenscabin 两把钥），
  GitHub 仍不通 ⇒ 本地提交 `bc582661` 与 tag `prod-20261103-1924` 尚未推到远端。
