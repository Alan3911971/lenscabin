import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.dialect.SpringStandardDialect;
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thymeleaf 3.1.2 表达式写法对照实验（复现生产 500 的根因，验证修复写法）。
 * 运行：javac -cp <cp> TTest.java && java -cp <cp>;. TTest
 */
public class TTest {

    public static class Factory {
        private Long id; private String factoryName;
        public Factory(Long id, String factoryName) { this.id = id; this.factoryName = factoryName; }
        public Long getId() { return id; }
        public String getFactoryName() { return factoryName; }
    }
    public static class Quota {
        private Long id; private Long factoryId; private Integer balance;
        public Quota(Long id, Long factoryId, Integer balance) { this.id = id; this.factoryId = factoryId; this.balance = balance; }
        public Long getId() { return id; }
        public Long getFactoryId() { return factoryId; }
        public Integer getBalance() { return balance; }
    }
    public static class Store {
        private Long id; private String storeName;
        public Store(Long id, String storeName) { this.id = id; this.storeName = storeName; }
        public Long getId() { return id; }
        public String getStoreName() { return storeName; }
    }
    public static class Decoration {
        private Long id; private Long storeId; private String templateName; private String primaryColor; private String status;
        public Decoration(Long id, Long storeId, String templateName, String primaryColor, String status) {
            this.id = id; this.storeId = storeId; this.templateName = templateName;
            this.primaryColor = primaryColor; this.status = status;
        }
        public Long getId() { return id; }
        public Long getStoreId() { return storeId; }
        public String getTemplateName() { return templateName; }
        public String getPrimaryColor() { return primaryColor; }
        public String getStatus() { return status; }
    }

    static TemplateEngine engine;

    static void run(String name, String tpl, Context ctx) {
        // 生产同款：ThymeleafEvaluationContext 由 Spring 注入，本地测试放一个空的
        org.springframework.context.support.GenericApplicationContext appCtx =
                new org.springframework.context.support.GenericApplicationContext();
        appCtx.refresh();
        ctx.setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,
                new ThymeleafEvaluationContext(appCtx, null));
        try {
            String out = engine.process(tpl, ctx);
            System.out.println("[OK]   " + name + "  =>  " + out.replaceAll("\\s+", " ").trim());
        } catch (Exception ex) {
            StringBuilder sb = new StringBuilder();
            Throwable t = ex;
            int depth = 0;
            while (t != null && depth < 6) {
                String m = t.getMessage();
                if (m != null) m = m.replaceAll("\\s+", " ");
                sb.append("\n         Cause[").append(depth).append("] ")
                  .append(t.getClass().getSimpleName()).append(": ")
                  .append(m == null ? "" : (m.length() > 200 ? m.substring(0, 200) + "..." : m));
                t = t.getCause();
                depth++;
            }
            System.out.println("[FAIL] " + name + sb);
        }
    }

    public static void main(String[] args) {
        StringTemplateResolver resolver = new StringTemplateResolver();
        resolver.setTemplateMode(TemplateMode.HTML);
        engine = new TemplateEngine();
        engine.setDialect(new SpringStandardDialect());
        engine.setTemplateResolver(resolver);

        // 公共数据：factories 非空，quotas 里有一条 factoryId=1（命中）和一条 99（不命中）
        Context ctx = new Context();
        ctx.setVariable("factories", List.of(new Factory(1L, "商家A"), new Factory(2L, "商家B")));
        ctx.setVariable("quotas", List.of(new Quota(1L, 1L, 100), new Quota(99L, 99L, 5)));
        ctx.setVariable("stores", List.of(new Store(1L, "门店一"), new Store(2L, "门店二")));
        ctx.setVariable("tryonQuotas", List.of(new Quota(1L, 1L, 100), new Quota(2L, 2L, 7)));
        Map<Long, String> factoryNames = new LinkedHashMap<>();
        factoryNames.put(1L, "商家A"); factoryNames.put(2L, "商家B");
        ctx.setVariable("factoryNames", factoryNames);
        Map<Long, Quota> quotaMap = new LinkedHashMap<>();
        quotaMap.put(1L, new Quota(1L, 1L, 100)); quotaMap.put(2L, new Quota(2L, 2L, 7));
        ctx.setVariable("tryonQuotaMap", quotaMap);

        System.out.println("===== A. 复现生产 500 的写法 =====");
        run("A1 选择体引用外层变量(原版iterator().next())",
            "<div th:each=\"q : ${quotas}\"><span th:text=\"${factories.?[id == q.factoryId].iterator().next().factoryName}\">x</span></div>", ctx);
        run("A2 选择体引用外层变量(size守卫版)",
            "<div th:each=\"q : ${quotas}\"><span th:text=\"${factories.?[id == q.factoryId].size() > 0 ? (factories.?[id == q.factoryId][0].factoryName ?: '-') : '-'}\">x</span></div>", ctx);
        run("A3 三元嵌在${}里带@{}链接表达式(SaaS旧模式)",
            "<a th:href=\"${quotas != null ? @{/admin/store/content/update/{id}(id=${quotas[0].factoryId})} : @{/admin/store/content/save}}\">x</a>", ctx);
        run("A4 #maps.keySet",
            "<span th:text=\"${#maps.keySet(factoryNames)}\">x</span>", ctx);

        System.out.println("===== B. 候选修复写法 =====");
        run("B1 控制器预算Map + Map[key]查找",
            "<div th:each=\"q : ${quotas}\"><span th:text=\"${factoryNames[q.factoryId] ?: '-'}\">x</span></div>", ctx);
        run("B2 Map查找 + 安全导航?. + Elvis",
            "<div th:each=\"s : ${stores}\"><span th:text=\"${tryonQuotaMap[s.id]?.balance ?: 0}\">x</span></div>", ctx);
        run("B3 条件表达式三元在${}外(商户模式)",
            "<a th:action=\"${quotas != null} ? @{/admin/store/content/update/{id}(id=${quotas[0].factoryId})} : @{/admin/store/content/save}\">x</a>", ctx);
        run("B4 |...|字面量拼接(备选)",
            "<a th:action=\"|${quotas != null ? '/admin/store/content/update/' + quotas[0].factoryId : '/admin/store/content/save'}|\">x</a>", ctx);
        run("B5 控制器算好最热(模板直取)",
            "<span th:text=\"${hottestFrame}\">x</span>", ctx);

        System.out.println("===== C. 边界：数据为空时 =====");
        Context empty = new Context();
        empty.setVariable("factories", List.of());
        empty.setVariable("quotas", List.of());
        empty.setVariable("factoryNames", Map.of());
        empty.setVariable("stores", List.of());
        empty.setVariable("tryonQuotaMap", Map.of());
        run("C1 空数据 Map查找",
            "<div th:each=\"q : ${quotas}\"><span th:text=\"${factoryNames[q.factoryId] ?: '-'}\">x</span></div>", empty);
        run("C2 空数据 安全导航",
            "<div th:each=\"s : ${stores}\"><span th:text=\"${tryonQuotaMap[s.id]?.balance ?: 0}\">x</span></div>", empty);
        run("C3 空数据 条件表达式",
            "<a th:action=\"${quotas != null} ? @{/update(id=${quotas[0].factoryId})} : @{/save}\">x</a>", empty);
    }
}
