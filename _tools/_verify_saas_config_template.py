# -*- coding: utf-8 -*-
"""只读静态校验：系统配置展示层分块模板（不渲染、不连库、不写文件）。
核对点：保存动作不变、提交字段集中在片段、占位块无可提交 input、覆盖计数与标签配对。"""
import io, sys

base = r"D:\workspace-java\lenscabin-platform\mod-admin\src\main\resources\templates\admin"
main = base + r"\saas-config.html"
frag = base + r"\fragments\config-row.html"


def read(p):
    with io.open(p, encoding="utf-8") as fh:
        return fh.read()


m = read(main)
f = read(frag)
checks = []


def chk(name, cond, extra=""):
    checks.append((name, bool(cond), extra))


# 主模板
chk("保存接口路径保持 /admin/saas/config/save", m.count("/admin/saas/config/save") == 1)
chk("表单 id=saasConfigForm 保留", 'id="saasConfigForm"' in m)
chk("cfgRow(entry) 插入调用=9(火山2+试戴主备治理2+omniroute1+旧旁线1+video1+AI剩余1+通用1)",
    m.count("cfgRow(entry)") == 9, "count=%d" % m.count("cfgRow(entry)"))
chk("主模板无直接 th:name(提交字段全部下沉到片段)", "th:name=" not in m)
chk("主模板无任何 <input>(待补键只给只读占位)", "<input" not in m)
chk("提交前同步 hidden 的 JS 选择器保留",
    "querySelectorAll('.secret-input')" in m and "secret-raw" in m)
chk("引用 AI配置组", "groups['AI配置']" in m)
chk("引用 火山引擎组", "groups['火山引擎']" in m)
chk("通用卡排除 AI配置/火山引擎/试戴主备治理三组",
    "groupEntry.key != 'AI配置' and groupEntry.key != '火山引擎' and groupEntry.key != '试戴主备治理'" in m)
chk("引用 试戴主备治理组", "groups['试戴主备治理']" in m)
chk("试戴主备治理卡按 volc.tryon.* / tryon.standby.* 分区渲染",
    "startsWith(entry.key,'volc.tryon.')" in m and "startsWith(entry.key,'tryon.standby.')" in m)
chk("片段逻辑路径 admin/fragments/config-row 被引用", "admin/fragments/config-row" in m)

# 片段
chk("片段定义 th:fragment=cfgRow(entry)", 'th:fragment="cfgRow(entry)"' in f)
chk("片段提交字段 config_<key> =2(secret hidden + 普通 text)",
    f.count("'config_' + ${entry.key}") == 2, "count=%d" % f.count("'config_' + ${entry.key}"))
chk("片段 secret-raw hidden 恰好1", f.count('class="secret-raw"') == 1)
chk("片段 secret-input 恰好1", f.count('class="form-control secret-input"') == 1)
chk("片段未初始化草稿徽标(draftKeys)", "draftKeys.contains(entry.key)" in f)

# 标签配对（粗校验）
for label, txt in [("主模板", m), ("片段", f)]:
    o, c = txt.count("<div"), txt.count("</div>")
    chk(label + " <div>/</div> 平衡", o == c, "open=%d close=%d" % (o, c))
chk("主模板 <form>/</form> 平衡", m.count("<form") == m.count("</form>"))
chk("主模板 <script>/</script> 平衡", m.count("<script") == m.count("</script>"))

fails = [c for c in checks if not c[1]]
for name, ok, extra in checks:
    print(("PASS" if ok else "FAIL"), "-", name, extra)
print("\nTOTAL=%d  FAIL=%d" % (len(checks), len(fails)))
sys.exit(1 if fails else 0)
