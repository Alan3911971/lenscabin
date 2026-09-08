# -*- coding: utf-8 -*-
import json, io, datetime
p = r"D:\workspace-java\lenscabin-platform\shared-memory.json"
with io.open(p, "r", encoding="utf-8") as f:
    mem = json.load(f)
mem["apk_tryon_kiosk"] = {
    "date": "2026-09-08",
    "app_name": "AI试镜舱",
    "apk": "D:\\workspace-java\\AI试镜舱_v1.0.0.apk (13KB debug 可安装)",
    "project": "D:\\workspace-java\\ai-tryon-apk\\",
    "package": "com.lenscabin.tryonkiosk / minSdk 26 / targetSdk 34 / 横屏锁定",
    "load_url": "https://lenscabin.com/tryon.html?kiosk=1",
    "impl": {
        "pure_native": "零 androidx 依赖纯 WebView 壳（onPermissionRequest 摄像头 grant / onShowFileChooser 相册 / 沉浸全屏 / 返回键5次退出 / 断网自动重试）",
        "front_camera": "kiosk 模式 getUserMedia 加 facingMode:'user' 前置自拍（已部署 tryon.html）"
    },
    "build_env": "JAVA_HOME=D:\\devtools\\jdk（C:\\tools JDK 损坏）；gradle-8.10.2 + AGP 8.5.2；SDK D:\\workspace-java\\android-sdk（dl.google.com 下载）",
    "install": "APK 传入 MatePad -> 点击安装 -> 允许未知来源（华为需允许'外部来源应用'）",
    "todo_next": "MatePad 实机验证（安装、摄像头权限、前置自拍、横屏、触摸）；如需正式发布可出 release 签名版"
}
mem["updated"] = datetime.datetime.now().strftime("%Y-%m-%d %H:%M")
with io.open(p, "w", encoding="utf-8") as f:
    json.dump(mem, f, ensure_ascii=False, indent=2)
print("MEM keys:", len(mem))
