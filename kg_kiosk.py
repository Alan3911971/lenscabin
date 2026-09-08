# -*- coding: utf-8 -*-
import io
p = r"D:\workspace-java\lenscabin-platform\docs\知识图谱.md"
with io.open(p, "r", encoding="utf-8") as f:
    txt = f.read()

add = """
## 平板试戴机 kiosk 模式（2026-09-08）

```
入口: tryon.html?kiosk=1  (HTML 挂 html.kiosk 类 -> 全屏隐藏 hero/nav/公告/footer)
  ├── 全部款式: GET /api/v1/products?page=0&size=60 (content[]; status=ACTIVE)
  │    映射 mainImage/images -> {id,name,image,price,brand,color,salesCount}
  │    初始渲染"全部款式"分组; analyze 后 推荐分组+全部款式 tab 并存(kioskMergeGroups)
  ├── 拍照倒计时: 拍照试戴->开始(金色按钮)->camCountdown 15s 覆盖层->camShootNow 自动拍照
  ├── 免登录: needLogin() kiosk 参数直接 return false（游客自助）
  └── 新顾客: 右上角按钮 kioskResetNow 整页重载（无自动重置倒计时条）
代码: /www/wwwroot/lenscabin.com/tryon.html 本地 D:\workspace-java\tryon_server.html
```
"""
# 插到 "## 当前完成状态" 之前
anchor = "## 当前完成状态（2026-09-08）"
txt = txt.replace(anchor, add + "\n" + anchor, 1)
# 更新完成状态行
old_done = "- ✅ 已交付：AI试戴全链路（上传→分析→推荐→生成→落库→可查）、性别/年龄推荐、镜腿+换一张、客服（前后台+发图/视频+转人工）、微信/支付宝支付+图标+跳转、商品前后端对接单表、手机端全站适配、Git 双向备份（GitHub+NAS）"
new_done = "- ✅ 已交付：AI试戴全链路（上传→分析→推荐→生成→落库→可查）、性别/年龄推荐、镜腿+换一张、客服（前后台+发图/视频+转人工）、微信/支付宝支付+图标+跳转、商品前后端对接单表、手机端全站适配、Git 双向备份（GitHub+NAS）、平板试戴机 kiosk 模式（全部款式+15s倒计时自动拍照+免登录+新顾客）"
txt = txt.replace(old_done, new_done, 1)
# 待办加 MatePad 实机
old_todo = "- 📌 待办：seedream 5.0 升级（火山控制台开通后切模型 ID）、后台商品打标设置页、30 岁年龄边界确认、NAS 仓库迁移共享文件夹（可选）"
new_todo = "- 📌 待办：seedream 5.0 升级（火山控制台开通后切模型 ID）、后台商品打标设置页、30 岁年龄边界确认、NAS 仓库迁移共享文件夹（可选）、华为 MatePad 实机验证 kiosk、旧 tryon-kiosk(Windows) 删除（用户暂停中）"
txt = txt.replace(old_todo, new_todo, 1)
with io.open(p, "w", encoding="utf-8") as f:
    f.write(txt)
print("KG_UPDATED", len(txt))
