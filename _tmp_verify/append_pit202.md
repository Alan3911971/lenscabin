
## 坑 #202：条目级 CRC 全过 ≠ 源码全对——拿自己构建的包当基线，比的是「我能否复现我自己」（2026-11-04 22:00）

- **现象**：坑 #201 的「取回」做完后，条目级 CRC 是 620=620、「仅生产有」=0、嵌套模块也全平，看着已经和生产对齐。
  今天换成本机 JDK17+Maven 重建、改用**方法级字节码比对**后，仍有 3 个方法丢逻辑：
  | 方法 | 生产行为 | git（取回后） | 后果 |
  |---|---|---|---|
  | `MerchantAppAiController.upload()` | 图片/视频/语音三类；视频 80MB 落 `videos/app`、语音 20MB 落 `audio/app`，返回体带 `kind` | **只支持图片、硬上限 20MB** | 照 git 发版，App 的录像/录音开单当场断（前端传视频被判「只支持图片」） |
  | `MerchantAppAiController.draftByIdOf()` | 顶层 `draftId` + `draftData.draftId`，兼容 Number / 字符串 id，`NumberFormatException` 兜底 | 只认顶层、只认 Number | 模型把 id 塞在草稿体里时「识别成功但拿不到草稿」 |
  | `MerchantAppAiController.nz()` | null → ""、字面量 "null" → "" | **方法不存在**，4 处调用点用的是 `str()` | App 草稿把 null 显示成 "null" |
- **为什么上一轮查不出来（这条最值钱）**：坑 #201 的 CRC 是拿**服务器 /tmp 构建出来的新包**去比生产包。
  两次构建同源、缺的是同一段源码，所以必然「一致」。
  ⇒ **拿自己构建的包当基线，证明不了它等于线上**；基线只能是**线上正在跑的那份 jar 本体**，
  且同名不同内容的类必须下钻到方法级看指令序列。
- **本轮换基线后的实测**（线上 `mod-merchant.jar` sha256 `46707b8b…`，620 条目）：
  * 外层：620=620、仅生产有 = 0、同名不同内容 = 6（1 个类 + `application.yml` + 3 个嵌套 jar + `pom.properties`）
  * 方法级归一化后：`mod-saas-core` 仅 `ModelRouterService` 家族有意差异（新增 `normalizeImageUrls`）；
    `mod-ai-agent` 的 `OrderAssistAgent` 只差方法声明顺序（`nvlOrNull` 位置）；
    `mod-common` 317 条目零类差异；控制器补回上述 3 处后只剩 `recognize()` 的 1 条指令差异，
    且是 javac 对 `if (x == null) { …; return; }` 的两种等价 codegen（反编译出的源码形状一致），不是逻辑差异。
- **判据**：
  1. 比对的「生产侧」必须是从生产机取回的**线上 jar**（sha256 存档），不许用本地构建物替代。
  2. 条目 CRC 只证明「类集合齐了」；同名不同内容的类必须下钻到方法级：
     `javap -p -c` 按方法切块，去掉指令偏移、常量池索引、`ldc/ldc_w` 宽度、跳转目标、方法声明顺序噪声后再比
     （工具 `_tools/compare_prod_bytecode.py`，单方法定位用 `_tools/diff_method.py`）。
  3. 反编译源码 ≠ 原始源码：编译器会折叠常量、重排方法、内联临时变量。
     说「等价」必须给出证据（差哪几条指令、为什么等价），不能凭「看起来一样」。
  4. 恢复生产代码时优先**照生产写法写**（例如 `kind.equals("video")` 不要自作聪明改成 `"video".equals(kind)`），
     否则等价性比对永远差 1-2 条指令，下次还得重新判一遍。
