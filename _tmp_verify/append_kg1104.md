
### 2026-11-04 22:15 · 生产等价性判定链路（替代「条目级 CRC 就够」的旧认知）

```
【比对基线】              ← 只能是线上 jar 本体（sha256 存档），不能用本地构建物
  /opt/lenscabin/mod-merchant.jar (线上, 46707b8b…, 620 条目)
        │
        ├─ ① 条目级 CRC（规矩 282）
        │     └─ 指标：仅生产有 = 0 / 同名不同内容清单
        │
        └─ ② 同名不同内容 → 下钻方法级（规矩 285）
              ├─ 取回 BOOT-INF/classes + 解出 BOOT-INF/lib/mod-*.jar（core_cls / ai_cls）
              ├─ javap -p -c 按方法切块
              ├─ 归一化噪声：指令偏移 / 常量池 #N / ldc·ldc_w / 跳转目标 / 方法声明顺序 / LF-CRLF
              └─ 工具：_tools/compare_prod_bytecode.py（汇总） + _tools/diff_method.py（单方法）
                        │
                        └─ 判定：归一化后指令序列一致 = 等价；不一致要给「差几条、为何等价」的证据
```

- **本机链路**：`D:\devtools\jdk-17.0.20.1+1` + `D:\devtools\apache-maven-3.9.16`（阿里云镜像），
  `mvn -o -Pprod -DskipTests -pl mod-merchant -am package` 增量 ~40s；产物 `mod-merchant/target/*.jar`（97MB fat jar）。
- **本轮实测差异面**（2026-11-04）：620=620、仅生产有 0；同名不同内容 6 条，下钻后实质差异只有
  `ModelRouterService`（新增 `normalizeImageUrls`，有意）+ `recognize()` 1 条等价 codegen。
- **已修复的 git 侧缺陷**：`upload()`（补视频/语音 + `kind`）、`draftByIdOf()`（补 `draftData.draftId` 与字符串 id）、
  `nz()`（null/"null" 清洗）——三者都是「生产有、git 无」，属坑 #201 的残余，由坑 #202 暴露。
- **线上状态**：`47018ce0…`（2026-11-04 22:09 上线），备份 `backup/mod-merchant.jar.bak-20261104-220841`。
