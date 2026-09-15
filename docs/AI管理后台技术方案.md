# 眼镜一体化AI管理后台 技术方案

> 版本：V1.0｜基于现有 lenscabin-platform 项目扩展
> 日期：2026-09-15

---

## 一、已确认决策汇总

| 序号 | 决策项 | 结论 |
|---|---|---|
| 1 | 集成方式 | 既有独立 AI 工作台入口，也在各业务模块里有快捷入口 |
| 2 | 项目形态 | 现有项目新增 `mod-ai-agent` 模块，与 mod-merchant/mod-site-api 并列，共享代码/数据库/登录态 |
| 3 | 业务正式库 | 直接复用现有 `lenscabin_com` 数据库和业务表（lc_order/lc_merchant_product/lc_store_refund 等） |
| 4 | 草稿数据表 | 合并到现有 `lenscabin_com` 数据库，表名加 `ai_` 前缀区分，不单独建库 |
| 5 | Agent 框架 | 独立开发轻量级 Agent 插件框架，不引入开源框架依赖，借鉴插件化设计思想 |
| 6 | 一期范围 | ③开单辅助Agent → ④商品录入Agent → ⑤仓管Agent → ①业务客服Agent（共4个，按此顺序开发） |
| 7 | AI 模型调用 | 一期对接 OmniRoute 模型聚合网关（http://lingdie.com:20128/v1，模型 high-availability），OmniRoute 已做多家模型聚合和高可用；门店/商家向 SaaS 购买 token |
| 8 | 安全边界 | Agent 只产出草稿，不直接写正式业务库；所有生效操作必须 PC 后台人工审核后由基座执行；双层防护（插件内硬编码校验 + 网关二次拦截） |

---

## 二、整体架构设计

```
┌─────────────────────────────────────────────────────────────────┐
│                        门店后台 (mod-merchant)                     │
│  ┌──────────────┐  ┌──────────────────────────────────────────┐  │
│  │  AI 工作台入口 │  │  各业务模块快捷入口（订单/商品/营销/客服）│  │
│  └──────┬───────┘  └──────────────────┬───────────────────────┘  │
│         │                             │                           │
│         └──────────────┬──────────────┘                           │
│                        │                                           │
│  ┌─────────────────────▼─────────────────────┐                    │
│  │         mod-ai-agent（新增模块）             │                    │
│  │  ┌──────────────────────────────────────┐  │                    │
│  │  │  Agent 插件层（10个Agent插件）         │  │                    │
│  │  │  客服/营销/数据/开单/商品/仓管/技术... │  │                    │
│  │  └──────────────┬───────────────────────┘  │                    │
│  │                 │                           │                    │
│  │  ┌──────────────▼───────────────────────┐  │                    │
│  │  │  Agent 框架核心                         │  │                    │
│  │  │  · 插件注册/发现/路由                   │  │                    │
│  │  │  · 边界校验拦截器（硬编码）             │  │                    │
│  │  │  · 对话上下文管理                       │  │                    │
│  │  │  · 草稿统一写入入口                     │  │                    │
│  │  │  · 审计日志                             │  │                    │
│  │  └──────────────┬───────────────────────┘  │                    │
│  └─────────────────┼──────────────────────────┘                    │
│                    │                                               │
└────────────────────┼───────────────────────────────────────────────┘
                     │
┌────────────────────▼───────────────────────────────────────────────┐
│                    mod-saas-core（核心服务层）                        │
│  ┌──────────────────────────┐  ┌──────────────────────────────┐    │
│  │  模型聚合层（新增）        │  │  现有服务（复用）              │    │
│  │  · ModelRouterService     │  │  · VolcAccountService        │    │
│  │  · 多模型提供商适配        │  │  · VolcSignerV4              │    │
│  │    （火山/百度/阿里/...）  │  │  · BalanceService            │    │
│  │  · 统一 OpenAI 兼容接口    │  │  · StoreQuotaModel           │    │
│  │  · 失败自动降级/切换       │  │  · QuotaConsumption          │    │
│  └──────────┬───────────────┘  │  · AiCallLog                  │    │
│             │                  └──────────────────────────────┘    │
│  ┌──────────▼───────────────┐                                      │
│  │  配额扣费层（复用+扩展）    │                                      │
│  │  · 按 token 预扣/实扣      │                                      │
│  │  · 失败退还                 │                                      │
│  │  · 消耗流水记录             │                                      │
│  └──────────────────────────┘                                      │
└─────────────────────────────────────────────────────────────────────┘
                     │
        ┌────────────┐
        │
┌───────▼──────────────────────┐
│        lenscabin_com          │
│     （业务正式库 + 草稿表）     │
│  业务表：                      │
│  lc_order / lc_merchant_product│
│  lc_store_refund / lc_user ... │
│                                │
│  AI草稿表（ai_ 前缀）：         │
│  ai_refund_compensate_draft   │
│  ai_marketing_activity_draft   │
│  ai_operation_report_draft ... │
│  （共15张）                     │
│                                │
│  模型配置表：                   │
│  lc_ai_model_provider          │
│  lc_ai_model_route             │
└────────────────────────────────┘
```

---

## 三、mod-ai-agent 模块结构

```
mod-ai-agent/
├── pom.xml                          # 依赖 mod-common, mod-saas-core
└── src/main/
    ├── java/com/lenscabin/ai/
    │   ├── AiAgentApplication.java      # （如果独立启动则需要，否则由 mod-merchant 扫描）
    │   │
    │   ├── core/                        # Agent 框架核心
    │   │   ├── AgentPlugin.java         # 插件接口（所有Agent实现此接口）
    │   │   ├── AgentPluginRegistry.java # 插件注册与发现
    │   │   ├── AgentRouter.java         # 请求路由到对应Agent
    │   │   ├── AgentContext.java        # 对话上下文（会话/历史/用户信息）
    │   │   ├── AgentRequest.java        # 统一请求封装
    │   │   ├── AgentResponse.java       # 统一响应封装
    │   │   ├── BoundaryChecker.java     # 边界校验接口
    │   │   ├── BoundaryInterceptor.java # 边界校验拦截器（网关二次拦截）
    │   │   ├── DraftWriter.java         # 草稿统一写入入口
    │   │   └── AuditLogger.java         # 审计日志（复用 common 审计）
    │   │
    │   ├── agent/                       # 10个Agent插件实现
    │   │   ├── CustomerServiceAgent.java    # ①业务客服Agent
    │   │   ├── TechAgent.java               # ②技术Agent
    │   │   ├── OrderAssistAgent.java        # ③开单辅助Agent
    │   │   ├── ProductImportAgent.java      # ④商品录入Agent
    │   │   ├── WarehouseAgent.java           # ⑤仓管Agent
    │   │   ├── MarketingAgent.java           # ⑥营销Agent
    │   │   ├── DataReportAgent.java          # ⑦数据运营Agent
    │   │   ├── MarvisContentAgent.java       # ⑧内容搜索生成Agent
    │   │   ├── MarvisVideoAgent.java         # ⑨视频Agent
    │   │   └── MarvisPublishAgent.java       # ⑩发布Agent
    │   │
    │   ├── controller/                  # 控制器
    │   │   ├── AiWorkbenchController.java    # AI 工作台页面
    │   │   ├── AgentChatController.java      # Agent 对话接口（REST）
    │   │   ├── DraftReviewController.java    # 草稿审核页面（待办/审核）
    │   │   └── AgentHistoryController.java   # 对话历史/任务记录
    │   │
    │   ├── service/                     # 业务服务
    │   │   ├── DraftReviewService.java       # 草稿审核服务（通过/驳回/编辑）
    │   │   ├── DraftApplyService.java        # 草稿生效服务（审核通过后写正式库）
    │   │   ├── ModelCallService.java         # 大模型调用服务（调 SaaS 聚合层）
    │   │   └── WechatNotifyService.java      # 微信通知服务（复用现有通知能力）
    │   │
    │   ├── entity/                      # 实体（映射 lenscabin_ai 库）
    │   │   ├── RefundCompensateDraft.java
    │   │   ├── MarketingActivityDraft.java
    │   │   ├── MarketingPromoteDraft.java
    │   │   ├── OperationReportDraft.java
    │   │   ├── BugTask.java
    │   │   ├── StoreDecorateDraft.java
    │   │   ├── RoleAdjustDraft.java
    │   │   ├── SalesAgentOrderDraft.java
    │   │   ├── BatchGoodsDraft.java
    │   │   ├── BatchGoodsItemDraft.java
    │   │   ├── WarehouseInoutDraft.java
    │   │   ├── MarketingMailReceiver.java
    │   │   ├── MarvisContentDraft.java
    │   │   ├── MarvisMediaDraft.java
    │   │   └── MarvisPublishTask.java
    │   │
    │   ├── repository/                  # Repository（lenscabin_ai 库）
    │   │   └── ...（对应15张表）
    │   │
    │   └── config/                      # 配置
    │       ├── AgentPluginConfig.java       # 插件扫描配置
    │       └── AiWebConfig.java             # 静态资源/拦截器配置
    │
    └── resources/
        ├── templates/ai/
        │   ├── workbench.html           # AI 工作台主页（Agent列表+对话区）
        │   ├── chat.html                # 对话页面（通用，按Agent类型加载）
        │   ├── draft-todo.html          # 草稿待办列表
        │   ├── draft-review.html        # 草稿审核详情页
        │   └── history.html             # 历史任务记录
        └── static/ai/
            ├── css/
            └── js/
                ├── ai-chat.js           # 对话前端逻辑
                └── ai-workbench.js      # 工作台逻辑
```

### 模块依赖关系

```
mod-ai-agent
  ├── 依赖 mod-common（实体/Repository/工具）
  ├── 依赖 mod-saas-core（模型聚合/配额/余额/火山账号）
  └── 被 mod-merchant 依赖（门店后台加载 AI 工作台页面和快捷入口）
```

> 注：mod-merchant 的 pom.xml 增加 mod-ai-agent 依赖，Spring Boot 启动时自动扫描 `com.lenscabin.ai` 包。

---

## 四、数据库设计

### 4.1 单数据库设计

所有表（业务正式表 + AI 草稿表 + 模型配置表）统一建在现有 `lenscabin_com` 数据库中。

| 表类型 | 表名前缀 | 说明 | 实体包 |
|---|---|---|---|
| 业务正式表 | lc_ | 现有业务表（订单/商品/库存/营销等） | com.lenscabin.common.entity |
| AI 草稿表 | ai_ | Agent 生成的草稿表（共15张） | com.lenscabin.ai.entity |
| 模型配置表 | lc_ai_ | SaaS 模型聚合层配置表 | com.lenscabin.common.entity |

> 注：AI 草稿表的实体放在 `com.lenscabin.ai.entity` 包下，但映射的是同一个 `lenscabin_com` 数据源，不需要双数据源配置。JPA 按实体包扫描即可。

### 4.2 lenscabin_ai 库 15 张草稿表

#### 通用字段（所有草稿表包含）

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT PK | 主键 |
| store_id | BIGINT | 门店ID |
| factory_id | BIGINT | 商家ID（冗余） |
| agent_type | VARCHAR(50) | 生成此草稿的Agent类型 |
| draft_status | VARCHAR(20) | PENDING（待审核）/ REJECTED（已驳回）/ APPROVED（已通过）/ APPLIED（已生效） |
| audit_admin_id | BIGINT | 审核人ID |
| audit_remark | VARCHAR(500) | 审核备注 |
| audit_time | DATETIME | 审核时间 |
| created_by | BIGINT | 创建人（提交者） |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 更新时间 |

#### 表清单

| 序号 | 表名 | 说明 | 核心字段 |
|---|---|---|---|
| 1 | ai_refund_compensate_draft | 退款赔付草稿 | order_no, customer_name, phone, refund_type(退款/赔付/补偿), amount, reason, solution, evidence_images(JSON) |
| 2 | ai_bug_task | bug处理工单 | bug_type(前端样式/功能异常/数据错误), page_url, description, screenshot, priority, fix_suggestion |
| 3 | ai_store_decorate_draft | 店铺装修草稿 | page_type(首页/详情页/活动页), layout_config(JSON), style_config(JSON), html_snippet |
| 4 | ai_role_adjust_draft | 角色权限调整草稿 | target_user_id, current_role, target_role, permission_changes(JSON), reason |
| 5 | ai_sales_agent_order_draft | 预开单草稿 | customer_name, phone, prescription(JSON), frame_id, lens_id, frame_price, lens_price, processing_fee, total_amount, guide_id |
| 6 | ai_batch_goods_draft | 商品批量上架草稿（主表） | batch_no, total_count, source_type(图片/压缩包/Excel), source_file |
| 7 | ai_batch_goods_item_draft | 商品批量上架草稿（明细表） | draft_id, product_name, spec, color, suggested_price, category, image_url, parse_confidence |
| 8 | ai_warehouse_inout_draft | 仓库出入库调拨盘点草稿 | biz_type(入库/出库/调拨/盘点), warehouse_id, items(JSON), total_amount,盘盈盘亏 |
| 9 | ai_marketing_activity_draft | 营销活动草稿 | activity_name, activity_type(优惠券/秒杀/团购/裂变), activity_config(JSON), goods_list(JSON), activity_desc, poster_copy |
| 10 | ai_marketing_promote_draft | 营销推广物料草稿 | relate_activity_id, promote_type(email/group_chat), email_templates(JSON), group_words_json(JSON), send_time_suggestion |
| 11 | ai_marketing_mail_receiver | 邮件收件人人工维护表 | email, name, tag, status, source（人工导入，Agent不爬虫） |
| 12 | ai_operation_report_draft | 数据运营报表草稿 | report_name, report_type(财务/运营/库存/销售/marketing), report_content(JSON), chart_data(JSON), export_url, source_query_sql（溯源） |
| 13 | ai_marvis_content_draft | 马维斯文案草稿 | content_type(热点文案/种草文/公告), title, content, tags(JSON), source_url |
| 14 | ai_marvis_media_draft | 马维斯音视频素材草稿 | media_type(图片/短视频/字幕/BGM), title, script, file_url, duration, related_content_id |
| 15 | ai_marvis_publish_task | 马维斯发布任务表 | content_id, platform(抖音/视频号/小红书/公众号), title, tags(JSON), cover_url, scheduled_time, status(待确认/已调度/已发布/失败), platform_response |

#### 附加表（SaaS模型聚合层，建在 lenscabin_com 或独立配置库）

| 表名 | 说明 |
|---|---|
| lc_ai_model_provider | AI 模型提供商配置（火山/百度/阿里/...，含 API Key/Endpoint/模型列表/优先级/状态） |
| lc_ai_model_route | 模型路由配置（按 Agent 类型/门店等级 路由到指定模型提供商） |

> 注：`lc_ai_model_provider` 和 `lc_ai_model_route` 是 SaaS 后台管理的配置表，建议建在 lenscabin_com 库（和 lc_saas_config 一起），由 mod-admin 管理。

---

## 五、Agent 插件接口规范

### 5.1 核心接口

```java
/**
 * Agent 插件接口 —— 所有 Agent 必须实现此接口
 * 插件能力封闭式固化，运行时不能动态新增/修改能力
 */
public interface AgentPlugin {

    /** Agent 唯一标识（如 CUSTOMER_SERVICE / MARKETING / DATA_REPORT） */
    String getAgentType();

    /** Agent 显示名称（如"业务客服Agent"） */
    String getAgentName();

    /** Agent 描述 */
    String getDescription();

    /** 允许的能力列表（硬编码，用于边界校验） */
    List<String> getAllowedCapabilities();

    /** 禁止的能力列表（硬编码，用于边界校验） */
    List<String> getForbiddenCapabilities();

    /**
     * 处理用户请求
     * @param request 统一请求（含用户输入、上下文、门店信息）
     * @return 统一响应（含草稿内容/建议/错误信息）
     */
    AgentResponse handle(AgentRequest request);

    /**
     * 插件内部硬编码边界校验（第一层防护）
     * 在 handle() 之前自动调用，越界直接拦截不进入业务逻辑
     */
    default BoundaryCheckResult checkBoundary(AgentRequest request) {
        // 默认实现：检查请求意图是否在 allowedCapabilities 内
        // 每个 Agent 可覆盖此方法，添加更精细的硬编码校验
        return BoundaryCheckResult.pass();
    }
}
```

### 5.2 统一请求/响应

```java
public class AgentRequest {
    private String agentType;          // 目标Agent类型
    private String userInput;          // 用户自然语言输入
    private Long storeId;              // 门店ID
    private Long factoryId;            // 商家ID
    private Long userId;               // 提交用户ID
    private String userRole;           // 用户角色
    private String sessionId;          // 会话ID（对话上下文）
    private Map<String, Object> context; // 附加上下文（如订单号/商品ID）
    private List<ChatMessage> history; // 对话历史
}

public class AgentResponse {
    private boolean success;
    private String message;             // 给用户的回复文本
    private String draftType;           // 生成的草稿类型（如 REFUND_COMPENSATE）
    private Long draftId;               // 生成的草稿ID（写入草稿库后）
    private Map<String, Object> draftData; // 草稿内容（JSON）
    private List<String> suggestions;   // 后续操作建议
    private String errorCode;
}
```

### 5.3 插件注册与路由

```java
/**
 * Agent 插件注册中心
 * Spring 启动时自动扫描所有实现 AgentPlugin 接口的 Bean 并注册
 */
@Service
public class AgentPluginRegistry {
    private final Map<String, AgentPlugin> plugins = new ConcurrentHashMap<>();

    @Autowired
    public void registerPlugins(List<AgentPlugin> pluginList) {
        for (AgentPlugin plugin : pluginList) {
            plugins.put(plugin.getAgentType(), plugin);
            log.info("Agent插件注册: {} - {}", plugin.getAgentType(), plugin.getAgentName());
        }
    }

    public AgentPlugin getPlugin(String agentType) {
        return plugins.get(agentType);
    }

    public List<AgentPlugin> getAllPlugins() {
        return new ArrayList<>(plugins.values());
    }
}

/**
 * Agent 路由器 —— 统一入口，负责：
 * 1. 网关二次边界拦截（第二层防护）
 * 2. 路由到对应 Agent
 * 3. 统一草稿写入
 * 4. 审计日志
 */
@Service
public class AgentRouter {

    private final AgentPluginRegistry registry;
    private final BoundaryInterceptor boundaryInterceptor;
    private final DraftWriter draftWriter;
    private final AuditLogger auditLogger;

    public AgentResponse route(AgentRequest request) {
        // 1. 网关二次边界拦截（第二层防护）
        BoundaryCheckResult gateResult = boundaryInterceptor.intercept(request);
        if (!gateResult.isPassed()) {
            auditLogger.logBlocked(request, gateResult.getReason());
            return AgentResponse.blocked(gateResult.getReason());
        }

        // 2. 路由到对应 Agent
        AgentPlugin plugin = registry.getPlugin(request.getAgentType());
        if (plugin == null) {
            return AgentResponse.error("AGENT_NOT_FOUND", "未找到对应Agent");
        }

        // 3. Agent 内部硬编码边界校验（第一层防护）
        BoundaryCheckResult pluginResult = plugin.checkBoundary(request);
        if (!pluginResult.isPassed()) {
            auditLogger.logBlocked(request, pluginResult.getReason());
            return AgentResponse.blocked(pluginResult.getReason());
        }

        // 4. 执行 Agent 业务逻辑
        AgentResponse response = plugin.handle(request);

        // 5. 统一写入草稿（如果 Agent 产出了草稿）
        if (response.isSuccess() && response.getDraftData() != null) {
            Long draftId = draftWriter.write(request, response);
            response.setDraftId(draftId);
        }

        // 6. 审计日志
        auditLogger.logAgentCall(request, response);

        return response;
    }
}
```

---

## 六、边界校验机制（双层防护）

### 6.1 第一层：插件内部硬编码校验

每个 Agent 覆盖 `checkBoundary()` 方法，硬编码校验规则。以营销Agent为例：

```java
@Override
public BoundaryCheckResult checkBoundary(AgentRequest request) {
    String input = request.getUserInput().toLowerCase();

    // 硬编码禁止：直接上线活动
    if (input.contains("上线") || input.contains("生效") || input.contains("立即发布")) {
        return BoundaryCheckResult.block("营销Agent仅生成活动草稿，不能直接上线活动。请提交草稿后由主管在PC后台审核上线。");
    }

    // 硬编码禁止：爬虫抓邮箱
    if (input.contains("爬") || input.contains("抓取邮箱") || input.contains("搜集邮箱")) {
        return BoundaryCheckResult.block("禁止爬虫抓取邮箱。收件人列表由人工导入维护。");
    }

    // 硬编码禁止：自动加群/群发
    if (input.contains("自动加群") || input.contains("自动群发") || input.contains("自动发消息")) {
        return BoundaryCheckResult.block("禁止自动加群、自动群发。加群和发送操作全部由人工执行。");
    }

    // 硬编码禁止：修改正式库商品价格
    if (input.contains("修改价格") || input.contains("改价")) {
        return BoundaryCheckResult.block("营销Agent不能修改正式库商品价格。如需调整价格，请通过商品管理模块操作。");
    }

    return BoundaryCheckResult.pass();
}
```

### 6.2 第二层：网关统一拦截

`BoundaryInterceptor` 做全局通用校验：

```java
@Service
public class BoundaryInterceptor {

    // 全局禁止关键词（所有Agent通用）
    private static final List<String> GLOBAL_FORBIDDEN_KEYWORDS = List.of(
        "删除数据库", "drop table", "truncate",
        "修改密码", "重置密码",
        "直接退款", "直接打款",
        "修改库存", "扣库存",
        "上线活动", "发布活动"
    );

    public BoundaryCheckResult intercept(AgentRequest request) {
        String input = request.getUserInput().toLowerCase();

        // 1. 全局关键词拦截
        for (String keyword : GLOBAL_FORBIDDEN_KEYWORDS) {
            if (input.contains(keyword)) {
                return BoundaryCheckResult.block("请求包含被禁止的操作: " + keyword + "。Agent仅生成草稿，所有生效操作需PC后台人工审核。");
            }
        }

        // 2. 小程序端请求拦截（小程序仅通知预览，不能发起业务变更）
        if ("WECHAT_MINIAPP".equals(request.getSource())) {
            return BoundaryCheckResult.block("微信小程序仅支持消息通知和草稿预览，业务变更请求请在PC后台提交。");
        }

        // 3. 用户权限校验（根据角色判断可使用的Agent）
        if (!hasPermission(request.getUserRole(), request.getAgentType())) {
            return BoundaryCheckResult.block("当前用户角色无权使用此Agent。");
        }

        return BoundaryCheckResult.pass();
    }
}
```

### 6.3 越界处理流程

```
用户请求
  ↓
网关二次拦截（BoundaryInterceptor）
  ├── 越界 → 直接拦截 + 写审计日志（blocked）+ 返回拒绝信息（不进入审批流程）
  └── 通过 ↓
Agent内部硬编码校验（checkBoundary）
  ├── 越界 → 直接拦截 + 写审计日志 + 返回拒绝信息
  └── 通过 ↓
Agent执行业务逻辑 → 生成草稿
  ↓
统一写入草稿库（draft_status=PENDING）
  ↓
生成待办 + 微信通知主管
  ↓
PC后台人工审核（编辑/驳回/通过）
  ↓
审核通过 → 基座执行正式业务落库
```

---

## 七、审批流设计

### 7.1 通用审批流程

```
Agent生成草稿（PENDING）
    ↓
基座生成待办任务 + 微信通知对应主管
    ↓
主管PC后台打开草稿审核页
    ├── 编辑修改草稿内容
    ├── 驳回（填写驳回原因）→ 草稿状态=REJECTED → 通知提交者
    └── 审核通过 → 草稿状态=APPROVED
                    ↓
            基座执行生效（DraftApplyService）
                    ├── 退款草稿 → 调用退款API + 更新订单状态
                    ├── 营销活动草稿 → 写入正式营销表 + 上线活动
                    ├── 报表草稿 → 标记已查看/导出
                    └── ...（按草稿类型执行对应生效逻辑）
                    ↓
            草稿状态=APPLIED（已生效）
                    ↓
            通知提交者"草稿已生效"
```

### 7.2 各 Agent 草稿审核人映射

| Agent | 草稿类型 | 审核角色 |
|---|---|---|
| ①业务客服Agent | 退款赔付草稿 | 店长/财务主管 |
| ②技术Agent | bug工单/装修草稿/角色调整 | 技术负责人/店长 |
| ③开单辅助Agent | 预开单草稿 | 店长/收银员 |
| ④商品录入Agent | 批量商品上架草稿 | 商品主管/店长 |
| ⑤仓管Agent | 出入库调拨盘点草稿 | 仓管主管/店长 |
| ⑥营销Agent | 营销活动草稿/推广物料 | 营销主管/店长 |
| ⑦数据运营Agent | 报表草稿（只读，无需生效） | 所有授权角色可查看 |
| ⑧⑨⑩马维斯Agent | 文案/素材/发布任务 | 内容运营/店长 |

### 7.3 审核页面功能

- 草稿列表（按状态筛选：待审核/已驳回/已通过/已生效）
- 草稿详情（展示 Agent 生成的完整草稿内容）
- 编辑功能（主管可直接修改草稿内容）
- 驳回（填写驳回原因，通知提交者）
- 通过（确认后基座执行生效）
- 溯源信息（展示 Agent 类型、提交人、提交时间、AI 模型、消耗 token）

---

## 八、大模型调用与 SaaS 聚合层设计

### 8.1 整体调用链路

```
门店后台 Agent（mod-ai-agent）
    ↓ 调用
ModelCallService（mod-ai-agent 内，封装调用）
    ↓ 调用
ModelRouterService（mod-saas-core，模型路由层，新增）
    ├── 一期：直接对接 OmniRoute（已做多家聚合+高可用）
    ├── 二期：可扩展直接对接火山/百度/阿里等多家
    ├── 配额预扣/实扣/失败退还
    └── 调用日志记录
    ↓
OmniRoute 模型聚合网关（http://lingdie.com:20128/v1）
    ├── 内部已聚合多家模型（火山/百度/阿里/...）
    ├── high-availability 模式：自动负载均衡+故障转移
    └── OpenAI 兼容接口
```

> **一期策略**：OmniRoute 已完成多家模型聚合和高可用（high-availability 模式），我们一期只需对接 OmniRoute 一家，不需要自己做多提供商路由和降级。ModelRouterService 预留多提供商扩展接口，二期可根据需要直接对接具体模型商。

### 8.2 ModelRouterService 设计

```java
/**
 * 模型路由服务
 * 一期：对接 OmniRoute 模型聚合网关（OpenAI 兼容接口）
 * 二期：可扩展直接对接多家模型提供商
 * 负责：配额扣费、调用日志、失败处理
 */
@Service
public class ModelRouterService {

    private final HttpClient httpClient;
    private final StoreQuotaModelRepository quotaRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final AiCallLogRepository callLogRepo;

    // OmniRoute 配置（一期，从 SaasConfig 读取）
    private static final String OMNIRoute_API_URL = "http://lingdie.com:20128/v1/chat/completions";
    private static final String OMNIRoute_MODEL = "high-availability";
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    /**
     * 统一对话补全接口（OpenAI 兼容）
     * @param agentType Agent类型（用于日志/统计）
     * @param storeId 门店ID（用于配额扣费）
     * @param messages 对话消息
     * @param maxTokens 最大token
     * @return AI 回复内容
     */
    public String chatCompletion(String agentType, Long storeId,
                                  List<ChatMessage> messages, int maxTokens) {
        // 1. 预扣配额（按预估 token）
        StoreQuotaModel quota = quotaRepo.findByStoreId(storeId).orElse(null);
        if (quota == null || quota.getBalance() < maxTokens) {
            throw new QuotaInsufficientException("模型额度不足，请充值");
        }
        quota.setBalance(quota.getBalance() - maxTokens);
        quotaRepo.save(quota);

        // 2. 调用 OmniRoute API
        try {
            String result = callOmniRouteApi(messages, maxTokens);
            long actualTokens = extractTokens(result);

            // 3. 实扣调整（多退少补）
            long diff = maxTokens - actualTokens;
            if (diff > 0) {
                quota.setBalance(quota.getBalance() + diff);
                quotaRepo.save(quota);
            }

            // 4. 记录消耗流水 + 调用日志
            logConsumption(storeId, agentType, actualTokens);
            logCall(storeId, "OmniRoute", agentType, actualTokens, "SUCCESS");

            return extractContent(result);
        } catch (Exception e) {
            // 5. 失败，全额退还配额
            quota.setBalance(quota.getBalance() + maxTokens);
            quotaRepo.save(quota);
            logCall(storeId, "OmniRoute", agentType, 0, "FAILED:" + e.getMessage());
            throw new ModelCallException("模型调用失败: " + e.getMessage());
        }
    }

    /**
     * 调用 OmniRoute API（OpenAI 兼容格式）
     */
    private String callOmniRouteApi(List<ChatMessage> messages, int maxTokens) {
        String requestBody = buildOpenAIRequestBody(OMNIRoute_MODEL, messages, maxTokens);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(OMNIRoute_API_URL))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + getOmniRouteApiKey())
                .timeout(Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new RuntimeException("OmniRoute returned " + response.statusCode() + ": " + response.body());
        }
        return response.body();
    }
}
```

### 8.3 OmniRoute 配置（一期）

一期通过 `lc_saas_config` 表配置 OmniRoute 连接参数，不需要单独的提供商配置表。

| 配置项 | config_key | 示例值 | 说明 |
|---|---|---|---|
| API 地址 | ai.omniroute.api_url | http://lingdie.com:20128/v1/chat/completions | OmniRoute 网关地址 |
| 模型名称 | ai.omniroute.model | high-availability | 高可用模式，OmniRoute 内部自动负载均衡+故障转移 |
| API Key | ai.omniroute.api_key | （加密存储） | OmniRoute 认证密钥 |
| 超时时间 | ai.omniroute.timeout | 60 | 秒 |

> **high-availability 模式**：OmniRoute 网关内部已聚合多家模型（火山/百度/阿里等），并自动做负载均衡和故障转移。我们的应用只需对接一个端点，无需自己处理多提供商路由和降级。

### 8.4 多提供商扩展（二期预留）

二期如需直接对接具体模型商（绕过 OmniRoute 或作为备用），可增加以下配置表：

**lc_ai_model_provider（模型提供商配置表，二期）**

| 字段 | 说明 |
|---|---|
| id | 主键 |
| provider_name | 提供商名称（火山方舟/百度文心/阿里通义） |
| provider_code | 提供商编码（VOLC/BAIDU/ALI） |
| api_endpoint | API 端点 |
| api_key | API Key（加密存储） |
| model_name | 模型名称 |
| priority | 优先级 |
| status | 状态（ACTIVE/DISABLED） |
| max_tokens / temperature | 模型参数 |

**lc_ai_model_route（模型路由配置表，二期）**

| 字段 | 说明 |
|---|---|
| id | 主键 |
| agent_type | Agent 类型 |
| store_level | 门店等级 |
| provider_id | 优先提供商ID |
| fallback_provider_ids | 降级提供商ID列表（JSON） |

> 一期不建这两张表，ModelRouterService 预留扩展接口，二期按需添加。

---

## 九、配额与扣费设计

### 9.1 复用现有机制

| 现有组件 | 用途 | 扩展点 |
|---|---|---|
| StoreQuotaModel | 门店 token 配额（余额/累计充值/累计消耗） | 直接复用 |
| QuotaConsumption | 额度消耗流水 | 增加 agent_type 字段区分 |
| BalanceService | 余额扣费/退还 | 直接复用 |
| AiCallLog | AI 调用日志 | 增加 agent_type 字段 |
| SaasQuotaController | SaaS 后台配额管理 | 增加 token 充值/套餐管理 |

### 9.2 扣费流程

```
Agent 发起模型调用
    ↓
预估 maxTokens
    ↓
检查 StoreQuotaModel.balance >= maxTokens
    ├── 不足 → 拒绝，提示"额度不足，请充值"
    └── 充足 → 预扣 balance -= maxTokens
                    ↓
            调用模型 API
                    ├── 成功 → 按实际 token 调整（多退少补）
                    └── 失败 → 全额退还 balance += maxTokens
                    ↓
            写 QuotaConsumption 流水 + AiCallLog 日志
```

### 9.3 token 充值（SaaS 后台）

- SaaS 后台管理门店 token 配额，支持手动充值
- 后续可扩展套餐购买（如 10万 token / 月）
- 门店后台展示当前 token 余额和消耗记录

---

## 十、前端入口设计

### 10.1 独立 AI 工作台入口

**位置**：门店后台侧边栏增加"AI 工作台"菜单项（在"交易管理"和"商品管理"之间或底部）

**页面结构**（ai/workbench.html）：

```
┌─────────────────────────────────────────────────────────┐
│  AI 工作台                              剩余Token: 12,580 │
├──────────┬──────────────────────────────────────────────┤
│          │                                              │
│ Agent列表 │          对话区域（chat.html 嵌入）           │
│          │                                              │
│ 🤖 客服   │  ┌────────────────────────────────────────┐ │
│ 📊 数据   │  │  对话消息列表（气泡式）                  │ │
│ 📢 营销   │  │                                        │ │
│ 📦 商品   │  │                                        │ │
│ 🏪 仓管   │  │                                        │ │
│ 💰 开单   │  │                                        │ │
│ 🔧 技术   │  │                                        │ │
│ 🎬 马维斯 │  ├────────────────────────────────────────┤ │
│          │  │  [输入框]  [发送按钮]                    │ │
│ ──────── │  └────────────────────────────────────────┘ │
│ 草稿待办(3)│                                              │
│ 历史记录   │                                              │
└──────────┴──────────────────────────────────────────────┘
```

**功能**：
- 左侧 Agent 列表，点击切换对话对象
- 右侧对话区域，支持多轮对话
- 底部输入框，支持发送文本/图片
- Agent 生成草稿后，对话中展示"草稿已生成，点击查看"链接
- 顶部展示当前 token 余额

### 10.2 各业务模块快捷入口

在现有业务页面增加"AI 助手"浮动按钮或入口：

| 页面 | 快捷入口 | 调用 Agent |
|---|---|---|
| 订单列表/详情 | "AI 客服"按钮（订单问题/退款咨询） | ①业务客服Agent |
| 退款管理 | "AI 退款方案"按钮 | ①业务客服Agent |
| 营销活动列表 | "AI 生成活动"按钮 | ⑥营销Agent |
| 优惠券/秒杀/团购 | "AI 优化"按钮 | ⑥营销Agent |
| 商品列表 | "AI 批量录入"按钮 | ④商品录入Agent |
| 入库/出库/盘点 | "AI 辅助"按钮 | ⑤仓管Agent |
| 报表/统计 | "AI 分析"按钮 | ⑦数据运营Agent |
| 导购开单 | "AI 开单辅助"按钮 | ③开单辅助Agent |
| 页面装修 | "AI 装修"按钮 | ②技术Agent |

**实现方式**：
- 浮动按钮固定在页面右下角，点击弹出对话弹窗（复用 ai-chat.js）
- 弹窗自动带入当前页面上下文（如订单号、商品ID）
- 对话中生成的草稿可直接在弹窗中预览

### 10.3 草稿审核入口

- 侧边栏"AI 工作台"下增加"草稿待办"子菜单，显示待审核数量角标
- 顶部导航栏增加待办提醒图标
- 微信通知中包含草稿审核链接（PC 端打开）

---

## 十一、一期四个 Agent 具体实现方案

### 11.1 ③开单辅助Agent（一期优先）

**功能定位**：导购通过微信端上传客户照片、姓名、手机号、眼镜度数，AI 生成预开单草稿，导购确认后基座生成付款二维码。

**实现要点**：

1. **信息采集**：
   - 导购通过微信端（H5 页面）录入：客户姓名、手机号、眼镜度数（球镜/柱镜/轴位/瞳距/近用ADD）
   - 支持上传验光单照片，AI OCR 识别度数信息
   - 支持上传客户面部照片，AI 推荐适合的镜架款式（复用现有脸型推荐能力）

2. **AI 智能推荐**：
   - 根据度数（高度数/低度数/散光）推荐适合的镜片（折射率/功能镜片）
   - 根据脸型/性别/年龄推荐镜架款式
   - 根据客户预算推荐商品组合

3. **预开单草稿生成**：
   - 写入 `ai_sales_agent_order_draft` 表
   - 包含：客户信息、处方信息（JSON）、镜架商品、镜片商品、加工费、价格明细、合计金额
   - 关联导购ID、门店ID

4. **导购确认与调整**：
   - 导购在 PC 端或微信端查看草稿
   - 可修改商品、数量、价格（折扣需主管授权）
   - 确认后提交审核

5. **生成付款码与正式订单**：
   - 主管/店长审核通过后，基座生成正式订单（`lc_order` + `lc_spectacle_order`）
   - 生成付款二维码（微信 NATIVE / 支付宝当面付）
   - 客户扫码支付，支付回调更新订单状态

6. **复用现有能力**：
   - 现有订单系统（OrderService / SpectacleOrder）
   - 现有支付系统（WechatPayService / 支付宝）
   - 现有商品库（MerchantProduct / LensProduct / Frame）
   - 现有脸型推荐（FaceAnalyzerService / FrameRecommenderService）
   - 现有导购体系（StoreStaff / GuideProfile）

**边界校验（硬编码）**：
- 禁止自动生成正式订单（仅生成预开单草稿）
- 禁止直接收款（付款由基座统一处理，生成付款码）
- 禁止修改标准售价（折扣需主管授权，记录折扣原因）
- 不触碰库存锁定/财务结算/营销活动
- 客户手机号格式校验，防止无效信息

---

### 11.2 ④商品录入Agent（一期）

**功能定位**：识别图片、压缩包、Excel 商品资料，解析商品名称、规格、颜色、数量、建议售价，输出批量商品上架草稿清单。

**实现要点**：

1. **三种资料录入方式**：
   - **单张/多张图片**：上传镜架/镜片实物图，AI 识别品牌、型号、颜色、材质、形状
   - **压缩包**：上传 ZIP 压缩包（含多张图片+可选说明文件），批量识别
   - **Excel 表格**：上传标准模板 Excel，解析商品名称、规格、颜色、数量、建议售价、分类

2. **AI 识别与解析**：
   - 图片识别：调用多模态大模型，识别眼镜商品属性
   - Excel 解析：Apache POI 解析表格，字段映射校验
   - 识别结果带置信度，低置信度条目标记"需人工确认"

3. **草稿生成**：
   - 主表 `ai_batch_goods_draft`：批次号、总数量、来源类型、来源文件、提交人
   - 明细表 `ai_batch_goods_item_draft`：关联主表ID、商品名称、规格、颜色、建议售价、分类ID、品牌ID、图片URL、识别置信度、状态（待确认/已确认/已拒绝）

4. **人工审核与编辑**：
   - 商品主管逐条审核草稿明细
   - 可修改商品信息、选择分类/品牌、设置实际售价、上传补充图片
   - 支持批量确认/批量拒绝
   - 低置信度条目高亮提示

5. **批量上架**：
   - 审核通过后，基座批量写入正式商品表（`lc_merchant_product`）
   - 同步创建商品图片（`lc_image_asset`）
   - 生成上架结果报告（成功数量/失败数量/失败原因）

6. **复用现有能力**：
   - 现有商品管理（MerchantProductService）
   - 现有分类/品牌管理（Category / Brand）
   - 现有图片存储（ImageAsset / 文件上传）

**边界校验（硬编码）**：
- 禁止直接上架商品（仅生成草稿，必须人工审核）
- 禁止修改正式库已有商品的价格/库存
- 识别置信度低于 70% 的条目强制标记"需人工确认"，不可批量通过
- 建议售价为 0 或异常高的条目标记异常
- Excel 模板格式校验，非标准模板拒绝解析

---

### 11.3 ⑤仓管Agent（一期）

**功能定位**：生成入库、出库、调拨业务草稿；盘点草稿生成，自动算盘盈盘亏；输出仓库基础流水报表。

**实现要点**：

1. **入库草稿生成**：
   - 输入：采购单号/送货单照片/手工录入商品明细
   - AI 识别送货单图片，提取商品名称、规格、数量、单价
   - 生成入库草稿，写入 `ai_warehouse_inout_draft`（biz_type=INBOUND）
   - 包含：供应商、仓库、商品明细（JSON）、总数量、总金额

2. **出库草稿生成**：
   - 输入：订单号/领料单/手工录入
   - 根据订单自动带出商品明细，生成出库草稿
   - biz_type=OUTBOUND

3. **调拨草稿生成**：
   - 输入：调出仓库、调入仓库、商品明细
   - 生成调拨草稿，biz_type=TRANSFER
   - 校验调出仓库库存是否充足

4. **盘点草稿与盘盈盘亏**：
   - 输入：盘点表（Excel/手工录入实盘数量）
   - AI 对比系统库存（`lc_store_inventory` / `lc_merchant_product.stock`）
   - 自动计算盘盈盘亏：差异数量、差异金额、差异率
   - 生成盘点草稿，biz_type=STOCKTAKE
   - 差异率超过阈值（默认 5%）的条目高亮，需更高权限审核

5. **仓库流水报表**：
   - 出入库汇总报表（按日/周/月）
   - 库存结余报表
   - 库存预警报表（低于安全库存）
   - 报表数据来自真实业务库，禁止 AI 编造

6. **审核生效**：
   - 仓管主管审核草稿
   - 审核通过后，基座更新真实库存：
     - 入库 → 增加库存 + 写入 `lc_inbound_order`
     - 出库 → 扣减库存 + 写入 `lc_outbound_order`
     - 调拨 → 调出仓扣减 + 调入仓增加 + 写入 `lc_transfer_order`
     - 盘点 → 按盘盈盘亏调整库存 + 写入 `lc_stocktake`
   - 记录库存变动日志（`lc_store_inventory_log`）

7. **复用现有能力**：
   - 现有进销存模块（InboundOrder / OutboundOrder / Stocktake / TransferOrder）
   - 现有库存表（StoreInventory / MerchantProduct.stock）
   - 现有库存日志（StoreInventoryLog）

**边界校验（硬编码）**：
- 禁止直接修改真实库存（仅生成草稿，必须审核后由基座生效）
- 无财务数据访问权限（不能查看成本/毛利/应收应付）
- 出库/调拨数量不能超过当前库存
- 盘点差异率超过 5% 的条目需店长级以上审核
- 负库存校验，禁止生成导致负库存的出库/调拨草稿

---

### 11.4 ①业务客服Agent（一期）

**功能定位**：接收用户咨询、投诉、bug反馈、退款赔付诉求，整理退款赔付补偿方案，输出业务处理草稿。

**实现要点**：

1. **咨询处理**：
   - 用户描述问题（如"订单收到的眼镜有划痕"、"戴了头晕"）
   - AI 分析问题类型：质量问题 / 物流问题 / 尺寸不符 / 佩戴不适 / 不喜欢 / 其他
   - 查询关联订单信息（订单状态、支付金额、购买商品、购买时间）
   - 生成处理建议：退货退款 / 换货 / 补偿 / 维修 / 重新验光

2. **退款赔付草稿生成**：
   - 生成退款赔付方案：退款金额、补偿金额、补偿方式（余额/优惠券/现金）、处理说明
   - 写入 `ai_refund_compensate_draft` 表
   - 关联订单号、客户姓名、手机号、问题描述、证据图片

3. **bug 反馈处理**：
   - 生成 bug 工单（`ai_bug_task` 表）
   - 包含：bug 类型（前端样式/功能异常/数据错误）、页面 URL、问题描述、截图、优先级、修复建议
   - 分配给技术人员处理

4. **审核生效**：
   - 店长/财务主管审核退款赔付草稿
   - 审核通过后，基座执行：
     - 退款 → 调用微信/支付宝真实退款 API + 更新订单状态 + 写入 `lc_store_refund`
     - 补偿 → 发放到客户余额/优惠券
   - bug 工单进入技术处理流程

5. **复用现有能力**：
   - 现有退款服务（RefundService，微信 APIv3 双向 TLS + 支付宝退款）
   - 现有退款实体（StoreRefund）
   - 现有订单系统（Order / SpectacleOrder）
   - 现有客服窗口（可对接，Agent 作为客服助手）

**边界校验（硬编码）**：
- 禁止直接退款/发放补偿金额（仅生成草稿，必须审核）
- 禁止操作价格、库存、订单状态、权限、营销活动
- 退款金额不能超过订单实付金额
- 大额退款（超过 500 元）需店长级以上审核
- 补偿金额超过 100 元需说明理由
- 无订单关联的退款请求标记"需人工核实"

---

## 十二、实施计划与里程碑

### 阶段一：基础框架搭建（预计 3-5 天）

| 任务 | 说明 |
|---|---|
| 1. 创建 mod-ai-agent 模块 | pom.xml、目录结构、Spring 扫描配置 |
| 2. 双数据源配置 | lenscabin_ai 数据源 + EntityManager + TransactionManager |
| 3. 建库建表 | 创建 lenscabin_ai 数据库 + 15张草稿表 + 2张模型配置表 |
| 4. Agent 核心框架 | AgentPlugin 接口、注册中心、路由器、请求/响应封装 |
| 5. 双层边界校验 | BoundaryChecker + BoundaryInterceptor |
| 6. 草稿统一写入 | DraftWriter + 通用字段处理 |
| 7. 审计日志 | 复用现有 AuditLogger，增加 Agent 调用日志 |
| 8. AI 工作台前端 | workbench.html + chat.html + ai-chat.js |

### 阶段二：OmniRoute 模型对接（预计 1-2 天）

| 任务 | 说明 |
|---|---|
| 1. ModelRouterService | 对接 OmniRoute 网关（http://lingdie.com:20128/v1，模型 high-availability），OpenAI 兼容接口调用 |
| 2. 配额扣费 | 复用 StoreQuotaModel + QuotaConsumption，预扣/实扣/失败退还 |
| 3. 调用日志 | AiCallLog 记录每次调用（模型/Agent/token/状态） |
| 4. 配置管理 | lc_saas_config 表存储 OmniRoute 配置（API URL/模型/Key/超时） |

### 阶段三：一期四个 Agent 开发（预计 7-9 天）

| 任务 | 说明 | 预计 |
|---|---|---|
| 1. 开单辅助Agent | 微信端信息采集 + 验光单OCR识别 + 智能推荐镜架镜片 + 预开单草稿 + 确认后生成正式订单+付款码 | 2天 |
| 2. 商品录入Agent | 图片/压缩包/Excel三种录入 + AI识别商品属性 + 批量草稿 + 人工审核 + 批量上架 | 2天 |
| 3. 仓管Agent | 入库/出库/调拨草稿 + 盘点算盘盈盘亏 + 仓库流水报表 + 审核后更新真实库存 | 2天 |
| 4. 业务客服Agent | 咨询处理 + 退款赔付草稿 + bug工单 + 审核后调真实退款API | 1-2天 |

### 阶段四：审批流与通知（预计 2-3 天）

| 任务 | 说明 |
|---|---|
| 1. 草稿审核页面 | draft-todo.html + draft-review.html（编辑/驳回/通过） |
| 2. 草稿生效服务 | DraftApplyService（按草稿类型执行对应生效逻辑） |
| 3. 微信通知 | 复用现有通知能力，草稿生成/审核结果通知 |
| 4. 历史记录 | history.html + AgentTask 复用 |

### 阶段五：快捷入口与联调（预计 2-3 天）

| 任务 | 说明 |
|---|---|
| 1. 各业务模块快捷入口 | 订单/营销/商品/仓管/报表页面增加 AI 浮动按钮 |
| 2. 上下文带入 | 快捷入口自动带入当前页面数据（订单号/商品ID） |
| 3. 端到端联调 | 三个 Agent 全流程测试（生成草稿→审核→生效） |
| 4. 部署上线 | 编译部署 + 数据库迁移 + 配置初始化 |

**总计预计：16-23 天（一期四个 Agent 完整闭环）**

---

## 十三、风险与注意事项

1. **草稿与正式表同库事务**：草稿表和业务正式表在同一个数据库，审核生效时可以用本地事务保证一致性，不需要分布式事务。

2. **自然语言转 SQL 的准确性**：AI 生成的 SQL 可能有误，必须做：
   - 语法校验
   - 表名/字段名白名单
   - 只读限制（只允许 SELECT）
   - 超时限制
   - 结果行数限制
   - 溯源 SQL 展示，方便人工核对

3. **AI 幻觉问题**：数据运营Agent 必须读真实数据，禁止编造。通过"AI 只生成 SQL，数据由程序查询返回"的方式避免 AI 直接编造数据。

4. **配额扣费准确性**：预扣/实扣/退还流程需仔细测试，避免多扣/少扣。

5. **模型 API 兼容性**：不同提供商的 OpenAI 兼容接口可能有细微差异，需逐个适配测试。

6. **现有 AiAgentService 处理**：项目中已有一个 AiAgentService（默认调 http://192.168.31.228:20128），新方案用 ModelRouterService 替代，旧的 AiAgentService 标记为 @Deprecated 或重构。

7. **安全审计**：所有 Agent 调用、边界拦截、审核操作都必须写审计日志，确保可追溯。

---

## 十四、后续二期/三期规划（参考）

**二期**：②技术Agent、⑧内容搜索生成Agent、⑨视频Agent、⑩发布Agent（马维斯虚拟办公室）

**三期**：⑦数据运营Agent、⑥营销Agent

---

> 本方案为 V1.0，后续根据开发过程中的实际情况调整。
