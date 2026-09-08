# -*- coding: utf-8 -*-
import json, io, datetime
p = r"D:\workspace-java\lenscabin-platform\shared-memory.json"
with io.open(p, "r", encoding="utf-8") as f:
    mem = json.load(f)
mem["kiosk_tryon"] = {
    "date": "2026-09-08",
    "entry": "https://lenscabin.com/tryon.html?kiosk=1",
    "local_file": "D:\\workspace-java\\tryon_server.html",
    "server_file": "/www/wwwroot/lenscabin.com/tryon.html",
    "features": {
        "fullscreen_ui": "kiosk 模式下隐藏 hero/nav/announcement/footer，stage 全屏（html.kiosk 类）",
        "all_products": "GET /api/v1/products?page=0&size=60 加载全部在售商品(ACTIVE)，映射 mainImage/images->image；初始显示'全部款式'，analyze 后推荐分组+全部款式 tab 并存",
        "photo_countdown": "拍照试戴->点'开始'->15秒倒计时覆盖层(大数字+请正视镜头)->自动拍照(camCountdown+camShootNow)",
        "no_auto_reset": "去掉 25s 自动重置倒计时条，改右上角'新顾客'按钮(kioskResetNow 保留)",
        "guest_login_skip": "needLogin() 开头 kiosk 参数直接 return false，游客自助免登录",
        "detect_source": "detectDeviceSource() kiosk=1 返回 KIOSK（记录来源用）"
    },
    "todo_next": "华为 MatePad 实机验证（微信内上传/摄像头权限）；旧 tryon-kiosk(Windows) 代码删除用户暂停中；kiosk 游客试戴记录不落库(无 customerId 跳过)待确认是否要导购跟进"
}
mem["updated"] = datetime.datetime.now().strftime("%Y-%m-%d %H:%M")
with io.open(p, "w", encoding="utf-8") as f:
    json.dump(mem, f, ensure_ascii=False, indent=2)
print("MEM_UPDATED keys:", len(mem))
