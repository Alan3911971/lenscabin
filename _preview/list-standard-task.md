# 列表页标准块改造 · 批量执行说明（2026-12-17）

## 背景
全站列表页统一到订单页确立的视觉标准。订单页已达标并上线，本任务把标准推广到其余列表页。

## 必读文件
1. `Y:/_preview/list-standard-spec.md` —— 完整规范（HTML/Controller 写法、硬性约束、自检方法）
2. `Y:/mod-merchant/src/main/resources/templates/merchant/fragments/list-standard.html` —— merchant 侧共享片段
3. `Y:/mod-admin/src/main/resources/templates/admin/fragments/list-standard.html` —— admin 侧共享片段（用 so-* 类名）
4. `Y:/mod-common/src/main/java/com/lenscabin/common/util/ListStats.java` —— 统计构建工具
5. `Y:/mod-merchant/src/main/resources/templates/merchant/marketing/coupon-records.html` —— 已完成样板页，照它的写法

## 共享资源已被前批改过，勿重复改
- `mod-merchant/src/main/resources/static/merchant/list-standard.css` —— 已含 `.pv2-stat-val.is-warn/.is-danger`
- `mod-admin/src/main/resources/static/admin/list-standard.css`
- `mod-merchant/src/main/resources/templates/merchant/layout.html` / `mod-admin/.../layout.html` —— 已引入上面的 css
- **不要修改这两个 css 和两个 layout**（会与其它并行批次冲突）。若需要新的 tone，只用现有的
  `accent` / `ok` / `warn` / `danger`。

## 每个页面做两件事

### A. HTML 改造
1. 在 `pv2-head` 区块之后、筛选区/表格之前插入指标卡：
```html
<!-- 指标卡：口径为全量数据，不受下方筛选影响 -->
<div th:replace="~{fragments/list-standard :: stats(${stats})}"></div>
```
2. 有筛选表单的，把外壳改成规范结构（`pv2-panel pv2-filters` + `pv2-panel-hd` + `pv2-panel-bd`）。
   **原有筛选控件的 name / th:selected / 请求参数一个字都不能改**，只换外壳。
3. 操作列：表格最后若无「操作」列，加 `<th style="width:96px">操作</th>`；
   每个数据行末尾加（merchant 用 row-*，admin 用 so-*）：
```html
<td>
  <span class="row-actions">
    <span class="row-act is-primary" title="查看详情">
      <i class="fas fa-eye"></i><span>详情</span>
    </span>
  </span>
</td>
```
   admin 侧换成 `<span class="so-actions">` + `<span class="so-act is-primary">`。
   该页确实有详情页链接时才用 `<a th:href="...">`；没有就用 `<span>`（避免点了 404）。
   空状态行的 `colspan` 要同步 +1。

### B. Controller 改造
找到该页面对应的 Controller（Grep 搜 `return "xxx"` 定位；merchant 返回**不带 merchant/ 前缀**的视图名，
admin 返回**带 admin/ 前缀**或相对路径，需实际确认），在返回视图前注入真实统计：
```java
model.addAttribute("stats", ListStats.of(
    ListStats.stat("总数", list.size()),
    ListStats.stat("生效中", count, "ok"),
    ...
));
```
- 加 import：`import com.lenscabin.common.util.ListStats;`
- 统计口径基于**全量数据**（筛选过滤之前），不能是筛选后的当前页
- 指标贴合业务语义（"生效优惠券"、"本月新增订单"、"待处理退款"…）
- 数值真实来自已有变量/实体字段，不写死

## 硬性约束
1. 不动任何 `th:*` 绑定、`onclick`、请求参数名
2. 不删原有内容，只加结构
3. 若页面原已有非标准 KPI 卡（如紫色 kpi-card 行），替换成标准块，避免同屏两套口径 —— 但要保证原有
   依赖那些 DOM id 的 JS 不报错（改用空值保护或同步更新 JS）
4. 语义不适合指标卡的页面可跳过，并在该页 HTML 顶部加注释说明原因
5. Controller 找不到或结构特殊的，只做 HTML 侧并加注释

## 自检（每页改完必做）
用 python 检查：
- 标签配平：`<div`/`</div>`、`<td`/`</td>`、`<th`/`</th>`、`<tr`/`</tr>`、`<table`/`</table>` 数量相等
  （正则用 `<div[\s>]`，排除注释和 style 块）
- `th:` 表达式括号配平
- `getElementById('xxx')` 引用的 id 在文件里存在
- 若页面有 JS 依赖被删/改的 DOM id，确认不会报错

## 不要跑 mvn
**不要执行 mvn compile / package** —— 多个批次并行会抢资源导致构建假失败。改完只做上面的 python 自检，
最终由主控统一编译、门禁、发版、验收。
