import zipfile, sys
jar = r"D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar"
z = zipfile.ZipFile(jar)
names = z.namelist()
# 校验模板是否更新
tpl = [n for n in names if n.endswith("templates/admin/volc-accounts.html")]
print("TPL:", tpl)
if tpl:
    data = z.read(tpl[0]).decode("utf-8", errors="replace")
    for key in ["模型配置", "巡检模型·供应商配置", "智云（聚合）模型", "providers/save", "阿里千问", "百度模型", "火山引擎账号列表（原功能保留）", "th:inline=\"none\""]:
        print(key, "->", key in data)
# 校验控制器 class 是否存在
cls = [n for n in names if n.endswith("AdminVolcAccountController.class")]
print("CTRL:", cls)
# 校验 layout 菜单
lay = [n for n in names if n.endswith("templates/admin/layout.html")]
if lay:
    ldata = z.read(lay[0]).decode("utf-8", errors="replace")
    print("MENU 模型配置 ->", "模型配置" in ldata, "| 火山账号配置 ->", "火山账号配置" in ldata)