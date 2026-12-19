# -*- coding: utf-8 -*-
"""零服务模板健壮性专项检查（不启动 Spring、不连库、不写文件）。
交叉核对：控制器下发模型属性 <-> 模板引用；null 保护；占位块零可提交控件；
片段 rawValues 兜底；片段引用一致；硬编码组名白名单；保存不新增键。"""
import io, re, sys

BASE = r"D:\workspace-java\lenscabin-platform"
main_p = BASE + r"\mod-admin\src\main\resources\templates\admin\saas-config.html"
frag_p = BASE + r"\mod-admin\src\main\resources\templates\admin\fragments\config-row.html"
ctrl_p = BASE + r"\mod-admin\src\main\java\com\lenscabin\admin\controller\SaasConfigController.java"


def rd(p):
    with io.open(p, encoding="utf-8") as f:
        return f.read()


m, f, c = rd(main_p), rd(frag_p), rd(ctrl_p)
checks = []


def chk(name, cond, extra=""):
    checks.append((name, bool(cond), extra))


# 1. 控制器下发模型属性 <-> 模板/片段引用
chk("控制器 add groups", 'addAttribute("groups", groups)' in c)
chk("控制器 add rawValues", 'addAttribute("rawValues", rawValues)' in c)
chk("主模板引用 groups", "groups[" in m)
chk("片段引用 rawValues", "rawValues" in f)
chk("视图名 admin/saas-config 与文件对应", 'return "admin/saas-config"' in c)

# 2. null 保护：业务卡外层保护计数
chk("火山引擎卡 null 保护=1", m.count("groups['火山引擎'] != null") == 1,
    "n=%d" % m.count("groups['火山引擎'] != null"))
chk("AI配置卡 null 保护=3(文本/视频/AI调度)", m.count("groups['AI配置'] != null") == 3,
    "n=%d" % m.count("groups['AI配置'] != null"))

# 3. 主模板（业务卡+占位说明）不得含可直接提交控件
chk("主模板无 <input 元素", "<input" not in m)
chk("主模板无 th:name 提交绑定", "th:name=" not in m)
chk("主模板无 th:value 绑定", "th:value=" not in m)
chk("主模板无静态 name=config_", 'name="config_' not in m)

# 4. 片段健壮性
chk("片段 rawValues 三元 null 兜底", "rawValues != null and rawValues.containsKey(entry.key)" in f)
chk("片段提交绑定=2(secret hidden + 普通 text)", f.count("'config_' + ${entry.key}") == 2)
chk("片段 secret 可见框无 name(不直接提交)", "secret-input" in f and "name=" not in
    [ln for ln in f.splitlines() if "secret-input" in ln][0])
chk("片段 secret if / unless 配对", 'th:if="${isSecret}"' in f and 'th:unless="${isSecret}"' in f)

# 5. 片段引用一致
ins = "admin/fragments/config-row :: cfgRow(entry)"
chk("主模板片段插入=7", m.count(ins) == 7, "n=%d" % m.count(ins))
chk("片段定义 cfgRow(entry)=1", 'th:fragment="cfgRow(entry)"' in f)

# 6. 硬编码 groups[...] 组名白名单（只允许 火山引擎 / AI配置）
hard = set(re.findall(r"groups\['([^']+)'\]", m))
chk("硬编码组名仅 {火山引擎,AI配置}", hard <= {"火山引擎", "AI配置"}, "found=%s" % sorted(hard))
chk("通用卡 th:if 排除两组", "groupEntry.key != 'AI配置' and groupEntry.key != '火山引擎'" in m)

# 7. 唯一表单/动作/提交按钮
chk("主模板 <form 恰好1", m.count("<form") == 1)
chk("保存动作 /admin/saas/config/save 恰好1", m.count("/admin/saas/config/save") == 1)
chk("提交按钮存在", 'type="submit"' in m)

# 8. 保存不新增键（控制器 orElse(null) 且无 null 分支 save）
chk("save 对缺失键 orElse(null) 跳过", "findByConfigKey(key).orElse(null)" in c)
save_block = c.split("@PostMapping(\"/save\")")[1].split("private void initDefaultConfig")[0]
chk("save 缺失键不调用 save(无 else 补建)", "if (config != null)" in save_block and "configRepo.save(config)" in save_block)

fails = [x for x in checks if not x[1]]
for name, ok, extra in checks:
    print(("PASS" if ok else "FAIL"), "-", name, extra)
print("\nTOTAL=%d FAIL=%d" % (len(checks), len(fails)))
sys.exit(1 if fails else 0)
