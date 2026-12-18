# admin/store 列表页标准块改造 · 执行说明（2026-12-17）

门店后台（`mod-admin/src/main/resources/templates/admin/store/**`）的既有设计语言是
`sp-*` / `so-*`，**不是** `pv2-*`。所以指标卡用 `statsSo` 片段（输出 `so-metrics` 结构），
操作列用 `so-actions` / `so-act`。

## 每个页面做三件事

### A. 指标卡
在页面头部区块（通常是 `<div class="sp-pagehead">...</div>` 整块结束之后）插入：

```html
<!-- 指标卡：口径为全量数据，不受下方筛选影响 -->
<div th:replace="~{admin/fragments/list-standard :: statsSo(${stats})}"></div>
```

### B. 操作列
表格最后若没有「操作」列，加 `<th style="width:96px">操作</th>`；
每个数据行末尾加：

```html
<td>
  <span class="so-actions">
    <span class="so-act is-primary" title="查看详情"><i class="fas fa-eye"></i><span>详情</span></span>
  </span>
</td>
```

- 该页确实有详情页链接时才用 `<a th:href="...">`，没有就用 `<span>`（避免 404）。
- 已有操作列的页面：把原有按钮保留，外层包一层 `so-actions`，并在最前面补「详情」。
- 空状态行的 `colspan` 同步 +1。

### C. Controller 注入真实统计
Controller 在 `mod-admin/src/main/java/com/lenscabin/admin/controller/`（用 Grep 搜 `return "xxx"` 定位，
store 页的视图名形如 `admin/store/xxx` 或 `store/xxx`）。在返回视图前：

```java
model.addAttribute("stats", ListStats.of(
    ListStats.stat("总数", list.size()),
    ListStats.stat("启用中", active, "ok"),
    ...
));
```

- import `com.lenscabin.common.util.ListStats;`
- 统计基于**全量数据**（筛选之前），数值来自已有变量/实体字段，不写死
- tone 只用 `accent` / `ok` / `warn` / `danger`（空串为默认）
- 若该页 Controller 找不到（可能是纯前端 JS mock 渲染），只做 HTML 侧，并在页面顶部加注释说明

## 硬性约束
1. 不动任何 `th:*` 绑定、`onclick`、请求参数名、DOM id
2. 不删原有内容，只加结构
3. 原页面若已有非标准 KPI 卡（如紫色 kpi 卡），替换成标准指标块避免两套口径
4. 不适用指标卡的（详情页/表单页）跳过，并在文件顶部加注释说明原因

## 自检
python 检查：标签配平（`<div`/`</div>`、`<td`/`</td>`、`<th`/`</th>`、`<tr`/`</tr>`、`<table`/`</table>`）、
`th:` 表达式括号配平、`getElementById` 引用的 id 存在。

## 不要跑 mvn
主控最后统一编译。
