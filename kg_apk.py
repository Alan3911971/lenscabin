# -*- coding: utf-8 -*-
import io
p = r"D:\workspace-java\lenscabin-platform\docs\知识图谱.md"
with io.open(p, "r", encoding="utf-8") as f:
    txt = f.read()

add = """
## AI试镜舱 APK（华为 MatePad 试戴机，2026-09-08）

```
产物: D:\workspace-java\AI试镜舱_v1.0.0.apk (13KB debug 可安装)
工程: D:\workspace-java\ai-tryon-apk\  (纯原生 WebView 壳, 零 androidx 依赖)
包名: com.lenscabin.tryonkiosk  minSdk26/targetSdk34  横屏锁定
加载: https://lenscabin.com/tryon.html?kiosk=1
能力: onPermissionRequest 摄像头 grant(前置 user) / onShowFileChooser 相册
      沉浸全屏 / 返回键5次退出 / 断网自动重试 / 常亮
构建: JAVA_HOME=D:\devtools\jdk + gradle-8.10.2 + AGP 8.5.2 + SDK(D:\workspace-java\android-sdk)
```
"""
anchor = "## 当前完成状态（2026-09-08）"
txt = txt.replace(anchor, add + "\n" + anchor, 1)
old_done = "- ✅ 已交付：AI试戴全链路（上传→分析→推荐→生成→落库→可查）、性别/年龄推荐、镜腿+换一张、客服（前后台+发图/视频+转人工）、微信/支付宝支付+图标+跳转、商品前后端对接单表、手机端全站适配、Git 双向备份（GitHub+NAS）、平板试戴机 kiosk 模式（全部款式+15s倒计时自动拍照+免登录+新顾客）"
new_done = "- ✅ 已交付：AI试戴全链路（上传→分析→推荐→生成→落库→可查）、性别/年龄推荐、镜腿+换一张、客服（前后台+发图/视频+转人工）、微信/支付宝支付+图标+跳转、商品前后端对接单表、手机端全站适配、Git 双向备份（GitHub+NAS）、平板试戴机 kiosk 模式（全部款式+15s倒计时自动拍照+免登录+新顾客+前置摄像头）、AI试镜舱 APK（WebView 壳 13KB 已构建）"
txt = txt.replace(old_done, new_done, 1)
with io.open(p, "w", encoding="utf-8") as f:
    f.write(txt)
print("KG_OK", len(txt))
