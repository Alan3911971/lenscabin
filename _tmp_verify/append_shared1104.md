
---

## 2026-11-04 22:15 生产对齐收口：本机可构建 + 方法级等价验收 + 发版带加固

**一、本机构建链路落地（规矩 286）**
- 装 `Maven 3.9.16`（`D:\devtools\apache-maven-3.9.16`）+ 复用已有 `JDK17`（`D:\devtools\jdk-17.0.20.1+1`），
  `~/.m2/settings.xml` 指向阿里云镜像；首建 5 分 24 秒，之后离线增量约 40 秒。**不再借生产机 /tmp 构建。**

**二、★ 推翻坑 #201 的验收结论：上一轮「已等价」是假的（坑 #202）**
- 上一轮是拿「服务器 /tmp 构建的新包」比生产包——两次构建同源同缺，必然全过。
- 换成**生产机取回的线上 jar**做基线、下钻到方法级后，git 里仍有 3 处丢逻辑：
  `upload()` 退化成「只支持图片 20MB」（生产支持图片/视频/语音 + `kind`）、
  `draftByIdOf()` 只认顶层 Number（生产兼容 `draftData.draftId` 与字符串）、
  `nz()` 方法整个丢失（null/"null" 没清洗）。**照 git 发版会当场打断 App 录像/录音开单。**
- 已按生产写法补回（`upload`/`draftByIdOf`/`nz` + 4 处调用点），重建后控制器只剩 `recognize()` 1 条指令差异，
  属 javac 对 `if (x==null){…return;}` 的等价 codegen。

**三、发版（2026-11-04 22:08-22:09，窗口内）**
- 门禁 `pre-deploy-verify.sh` 实跑：**全部 PASS，WARN × 0**。
- 备份 `backup/mod-merchant.jar.bak-20261104-220841`（= 线上 `46707b8b…`）；新包 `47018ce0…`，97,537,608 B，sha256 上下一致。
- 重启后：8090 监听、`Started MerchantApplication in 12.975s`、NRestarts=0、`GET /merchant/login` 200、
  `POST /merchant/api/app/ai/recognize` 401（映射在）、重启后 ERROR 0（日志里那条 ERROR 是 08:52 的字体 404，与本轮无关）。
- 本次上线内容 = 生产既有行为（无变化）+ `ModelRouterService.normalizeImageUrls`（相对路径公网补全，绝对地址放过、空串丢弃）。

**四、工具沉淀**
- `_tools/compare_prod_bytecode.py`：条目 CRC + 方法级归一化等价判定（消偏移/常量池/ldc 宽度/跳转/方法顺序/LF-CRLF）。
- `_tools/diff_method.py`：单方法差异定位，用于「只差 1-2 条指令」的最后判定。
- 用法示例：`python _tools/compare_prod_bytecode.py --prod <线上类目录> --local mod-merchant/target/classes --only-real`

**五、遗留**
- App 端「拍视频/录语音开单」真机回归需用户触发一次（服务端已与生产同源，风险仅限新加的相对路径补全）。
- 生产 11-03 版 tag：`prod-20261103-1924`（见本提交）。
