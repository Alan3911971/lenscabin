# 列表页「标准块」改造规范（2026-12-17）

全站列表页统一到订单页确立的视觉标准。**每个页面都要改，不要跳过。**

## 标准结构（自上而下）

```
1. 页头 pv2-head          （已有，通常不用动）
2. 指标卡 pv2-stats       ← 缺这个，必须补
3. 筛选区 pv2-filters     （有筛选条件就要用规范外壳）
4. 数据面板 pv2-panel + 表格
5. 操作列「详情 + ⋯更多」
```

## ① 指标卡（最关键，必须有）

### HTML —— 一行调用共享片段
```html
<!-- 指标卡：口径为全量数据，不受下方筛选影响 -->
<div th:replace="~{fragments/list-standard :: stats(${stats})}"></div>
```

放在 `pv2-head` 之后、筛选区之前。

### Controller —— 注入真实统计
```java
model.addAttribute("stats", ListStats.of(
    ListStats.stat("总数", list.size()),
    ListStats.stat("已生效", enabled, "ok"),
    ListStats.stat("本月新增", monthNew, "accent")
));
```

- `ListStats` 位于 `com.lenscabin.common.util.ListStats`
- tone 取值：`accent`（主色强调）/ `ok`（绿）/ `warn`（橙）/ `danger`（红），默认空
- **统计口径必须是全量数据，不能是筛选后的当前页数据**（否则用户筛选一下数字就变小，会误解）
- 数字要真实来自数据库聚合，不要写死

### merchant 侧片段路径
`~{fragments/list-standard :: stats(${stats})}`
（merchant 的 Thymeleaf 前缀是 `classpath:/templates/merchant/`，片段文件在
`mod-merchant/src/main/resources/templates/merchant/fragments/list-standard.html`）

### admin 侧片段路径
`~{fragments/list-standard :: stats(${stats})}`
（admin 前缀是 `classpath:/templates/`，片段文件在
`mod-admin/src/main/resources/templates/admin/fragments/list-standard.html`）
admin 侧页面模板在 `templates/admin/` 下，用 `~{fragments/...}` 也是指
`templates/admin/fragments/...`（admin 前缀指向 templates 根，需按实际解析结果调整，
若不通则用 `~{admin/fragments/list-standard :: stats(${stats})}`）

**重要**：admin 片段里的类名要同时在 admin 侧 CSS 里存在。admin 已定义
`pv2-stats` / `pv2-stat` / `pv2-stat-lbl` / `pv2-stat-val` / `pv2-panel` / `pv2-filters`
（见 `mod-admin/src/main/resources/static/admin/layout-v2.css` 与 `saas-ops-v2.css`）。

## ② 筛选区规范外壳

```html
<div class="pv2-panel pv2-filters">
  <div class="pv2-panel-hd">
    <span class="pv2-panel-title"><i class="fas fa-filter"></i>筛选条件</span>
    <div class="pv2-panel-actions">
      <a th:href="@{/xxx}" class="obtn obtn-secondary obtn-sm"><i class="fas fa-undo"></i>重置全部</a>
    </div>
  </div>
  <div class="pv2-panel-bd">
    <form class="row g-2 align-items-end" method="get" th:action="@{/xxx}">
      ...原有筛选控件原样保留...
      <div class="col-md-9 text-end">
        <button type="submit" class="btn btn-primary btn-sm me-2"><i class="fas fa-filter me-1"></i>筛选</button>
        <a th:href="@{/xxx}" class="btn btn-outline-secondary btn-sm">重置</a>
      </div>
    </form>
  </div>
</div>
```

- **原有筛选控件的 name / th:selected / 请求参数一个都不能改**（改了功能就坏了）
- 只换外壳，控件内容原样搬进去

## ③ 操作列「详情 + ⋯更多」

### 无详情页的列表（多数情况）
```html
<td>
  <span class="row-actions">
    <span class="row-act is-primary" title="查看详情">
      <i class="fas fa-eye"></i><span>详情</span>
    </span>
  </span>
</td>
```
> 注意：没有详情页时**不要**放 `<a href>`（点了 404）。用 `<span>` 即可。
> 若确实有详情页，用 `<a th:href="@{/xxx/{id}(id=${row.id})}" class="row-act is-primary" title="查看详情">`。

### 有详情页时，共享片段：
```html
<td th:replace="~{fragments/list-standard :: rowActions(@{/xxx/{id}(id=${row.id})}, ${row.id})}"></td>
```

### 表头要加操作列宽
```html
<th style="width:96px">操作</th>
```

### CSS（若页面没有，merchant 用 `orders.html` 里的那套；admin 用 `admin/store/orders/list.html` 的 so-* 那套）
merchant 侧 `.row-act` / `.row-actions` / `.row-more-menu` 规则已存在于
`mod-merchant/src/main/resources/templates/merchant/orders.html` 的 pageStyle 块里
（该样式在 `orders.html` 内联，其它页面**不会自动继承** → 需要在页面自己的 style 块里
补上，或把这套规则提到公共 CSS `list-standard.css` 里）。

**推荐做法**：把 `.row-actions` / `.row-act` / `.row-more-menu` 三套规则抽到
`mod-merchant/src/main/resources/static/merchant/list-standard.css`，在
`mod-merchant/src/main/resources/templates/merchant/layout.html` 的 head 片段里引入
（要排在 `design-ybg-v3.css` 之后），然后各页面就不用各自带样式了。
admin 侧同理放到 `mod-admin/src/main/resources/static/admin/list-standard.css`。

## 硬性约束

1. **不要动任何 `th:*` 绑定、`onclick`、请求参数名** —— 改了功能就坏
2. **不要删原有内容** —— 只加结构、换外壳
3. 每个改完的页面必须：
   - `model.addAttribute("stats", ...)` 的 import 要加 `com.lenscabin.common.util.ListStats`
   - 指标数值来自真实数据，不能写死
4. 改完自检：
   - 标签配平（div/table/tr/td 数量 open==close）
   - `th:` 表达式括号配平
   - `getElementById` 引用的 id 都存在
