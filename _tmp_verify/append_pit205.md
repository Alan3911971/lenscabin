
## 坑 #205：模板「结构校验全过」不等于「能渲染」——21 项文本检查 PASS，仍只有真跑一次 Thymeleaf 才算验证（2026-11-04 23:55）

- **现象**：P2 给配置页加「试戴主备治理」卡片后，`_tools/_verify_saas_config_template.py` 全绿
  （div 平衡 50=50、片段引用正确、无裸 `<input>`、JS 选择器保留），看起来可以直接发。
  但这些检查全是**字符串层面的**，证明不了 `th:each` + `th:if` 前缀过滤 + `th:insert` 片段 + 片段内
  `${draftKeys.contains(entry.key)}` 这四层组合在运行时能求值。
- **离线渲染的两次失败都不是模板 bug**，值得记住，否则会误判成自己写错了：
  1. 直接用 `SpringTemplateEngine` + `ClassLoaderTemplateResolver` 渲染 → 抛
     `LinkExpression.executeLinkExpression`：`@{/static/...}` 这类链接表达式需要 Web 上下文（`ILinkBuilder`），
     纯 Spring 上下文里无解。
  2. 补上 `session` 变量后再渲染 → 抛 `EL1007E: Property or field 'session_user' cannot be found on null`：
     `layout.html` 的 sidebar 片段依赖登录态，与本改动无关。
- **可行做法（已沉淀为 `_tools/render_check_saas_config.java`）**：
  1. 解包待发 jar（用的是**打包进 jar 的真实模板**，不是仓库源码，避免又踩「生效树错位」）；
  2. 副本里把 `@{...}` 正则替换成字符串字面量 `'...'`（合法 Thymeleaf 表达式）；
  3. 副本里把 `~{admin/layout :: *}` 换成 `th:if="${false}"`（layout 不是本次改动对象）；
  4. `FileTemplateResolver` 指向副本 + 构造 `groups/rawValues/draftKeys` 三个 model 变量 → `process()`；
  5. 断言不只看「有没有」，还要看「出现几次」：
     - `HAS_GOV_CARD/HAS_VOLC_GATE/HAS_PARAM_BLOCK/HAS_DRAFT_BADGE/HAS_RUNTIME_NOTE` 全 true；
     - `OCC_<key>=2`（单行内「说明 + 键名」各一次；**若被通用卡重复渲染会是 4**）；
     - `RAW_SECRET_LEAK=1`（密钥原文只出现在 `secret-raw` hidden 里，可见框保持掩码）。
- **生产侧三级证据链**（本轮实际做法，可复用）：
  | 级 | 手段 | 证明什么 |
  |---|---|---|
  | 1 | 打好的 jar + 副本模板离线渲染 | 模板语法与表达式可求值 |
  | 2 | 建**临时** `SAAS_ADMIN` 账号（bcrypt 现生成）→ `curl -H 'Host: saas.lenscabin.com'` 登录 → `GET /admin/saas/config` | 生产真实上下文渲染 200，页面含新卡片 |
  | 3 | 同一会话 `POST /admin/saas/config/save` 传一个白名单测试键 → 查库 | G2 建档链路通、`description` 来自策略登记而非默认值 |
  级 2/3 结束后**必须删临时账号与测试行**，并回查 `count=0`。
- **判据**：凡改 `.html` 模板，交付前必须给「渲染级」证据（截图 / 渲染产物 / 生产 200 + 关键节点断言）。
  文本结构校验只能当第一道闸，不能当验收依据。反过来也一样：渲染通过不代表结构合规，
  两者是不同维度的证据，都要有。
