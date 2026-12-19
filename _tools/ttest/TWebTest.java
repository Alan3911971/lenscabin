import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.dialect.SpringStandardDialect;
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.web.IWebExchange;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Web 上下文下的表达式验证（复刻生产 SpringWebContext 链路）：
 * 验证三元条件表达式 + @{} 链接、Map 查找等最终上线写法。
 */
public class TWebTest {

    static TemplateEngine engine;

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> iface, InvocationHandler h) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, h);
    }

    static IWebExchange mockExchange() {
        // WebContext 的变量是存进 exchange 属性里的，必须给真实 backing map，否则所有变量丢失
        Map<String, Object> attrs = new HashMap<>();
        return proxy(IWebExchange.class, (p, m, args) -> {
            switch (m.getName()) {
                case "getLocale": return Locale.CHINA;
                case "getCharacterEncoding": return "UTF-8";
                case "getContentType": return "text/html";
                case "getAttributeMap": return attrs;
                case "getAllAttributeNames": return attrs.keySet();
                case "getAttributeCount": return attrs.size();
                case "getAttributeValue": return attrs.get(args[0]);
                case "containsAttribute": return attrs.containsKey(args[0]);
                case "setAttributeValue": attrs.put((String) args[0], args[1]); return null;
                case "removeAttribute": attrs.remove(args[0]); return null;
                case "transformURL": return args[0];
                case "getApplication":
                    return proxy(org.thymeleaf.web.IWebApplication.class, (p2, m2, a2) -> {
                        if (m2.getName().equals("getContextPath")) return "";
                        return null;
                    });
                case "getRequest":
                    return proxy(org.thymeleaf.web.IWebRequest.class, (p3, m3, a3) -> {
                        switch (m3.getName()) {
                            case "getApplicationPath": return "";
                            case "getRequestPath": return "/test";
                            case "getPathWithinApplication": return "/test";
                            case "getMethod": return "GET";
                            case "getScheme": return "http";
                            case "getServerName": return "127.0.0.1";
                            case "getServerPort": return 8089;
                            case "getQueryString": return "";
                            case "getParameterMap": return new HashMap<>();
                            case "getParameterCount": return 0;
                            case "getAllParameterNames": return java.util.Collections.emptySet();
                            case "getParameterValues": return new String[0];
                            case "containsParameter": return false;
                            case "getHeaderMap": return new HashMap<>();
                            case "getHeaderCount": return 0;
                            case "getAllHeaderNames": return java.util.Collections.emptySet();
                            case "getHeaderValues": return new String[0];
                            case "containsHeader": return false;
                            case "getCookieCount": return 0;
                            case "getAllCookieNames": return java.util.Collections.emptySet();
                            case "getCookieMap": return new HashMap<>();
                            case "getCookieValues": return new String[0];
                            case "containsCookie": return false;
                            default: return null;
                        }
                    });
                case "getSession": return null;
                case "getPrincipal": return null;
                default: return null;
            }
        });
    }

    static void runWeb(String name, String tpl, Map<String, Object> vars) {
        org.springframework.context.support.GenericApplicationContext appCtx =
                new org.springframework.context.support.GenericApplicationContext();
        appCtx.refresh();
        Map<String, Object> all = new HashMap<>(vars);
        all.put(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,
                new ThymeleafEvaluationContext(appCtx, null));
        WebContext ctx = new WebContext(mockExchange(), Locale.CHINA, all);
        try {
            String out = engine.process(tpl, ctx);
            System.out.println("[OK]   " + name + "  =>  " + out.replaceAll("\\s+", " ").trim());
        } catch (Exception ex) {
            StringBuilder sb = new StringBuilder();
            Throwable t = ex; int d = 0;
            while (t != null && d < 4) {
                String msg = t.getMessage();
                if (msg != null) msg = msg.replaceAll("\\s+", " ");
                sb.append("\n         Cause[").append(d).append("] ").append(t.getClass().getSimpleName())
                  .append(": ").append(msg == null ? "" : (msg.length() > 180 ? msg.substring(0, 180) + "..." : msg));
                t = t.getCause(); d++;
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

        // ===== 复刻生产数据的上下文 =====
        Map<String, Object> vars = new HashMap<>();
        vars.put("quotas", List.of(new TTest.Quota(1L, 1L, 100), new TTest.Quota(99L, 99L, 5)));
        vars.put("stores", List.of(new TTest.Store(1L, "门店一"), new TTest.Store(2L, "门店二")));
        Map<Long, String> factoryNames = new LinkedHashMap<>();
        factoryNames.put(1L, "商家A"); factoryNames.put(2L, "商家B");
        vars.put("factoryNames", factoryNames);
        Map<Long, TTest.Quota> tryonQuotaMap = new LinkedHashMap<>();
        tryonQuotaMap.put(1L, new TTest.Quota(1L, 1L, 100));
        vars.put("tryonQuotaMap", tryonQuotaMap);
        vars.put("modelQuotaMap", new LinkedHashMap<>());
        vars.put("content", null);
        vars.put("promotion", null);
        vars.put("product", null);

        System.out.println("===== W. Web 上下文（生产同款链路） =====");
        // 决定性用例：SaaS 创建页不传 content/promotion（变量缺失=null），then 分支引用 ${content.id}
        runWeb("W1 条件表达式+@{}：content 缺失（创建页，验惰性求值）",
            "<form th:action=\"${content != null} ? @{/admin/store/content/update/{id}(id=${content.id})} : @{/admin/store/content/save}\" method=\"post\">x</form>", vars);
        runWeb("W2 条件表达式+@{}：promotion 缺失（创建页，验惰性求值）",
            "<form th:action=\"${promotion != null} ? @{/admin/store/promotion/update/{id}(id=${promotion.id})} : @{/admin/store/promotion/save}\" method=\"post\">x</form>", vars);
        runWeb("W3 商户同款：product 缺失（对照）",
            "<form th:action=\"${product.id != null} ? @{/merchant/products/update/{id}(id=${product.id})} : @{/merchant/products/save}\" method=\"post\">x</form>", vars);
        runWeb("W4 quota-model Map查找（命中+未命中）",
            "<div th:each=\"q : ${quotas}\"><span th:text=\"${factoryNames[q.factoryId] ?: '-'}\">x</span></div>", vars);
        runWeb("W5 store-quota Map+安全导航（有额度+无额度）",
            "<div th:each=\"s : ${stores}\"><span th:text=\"${tryonQuotaMap[s.id]?.balance ?: 0}\">a</span><span th:text=\"${modelQuotaMap[s.id]?.balance ?: 0}\">b</span></div>", vars);

        // edit 分支：对象非空（SaaS 编辑页确实传了对象）
        Map<String, Object> vars2 = new HashMap<>(vars);
        vars2.put("content", new TTest.Quota(7L, 7L, 3));   // 复用 Quota 当 content（有 id）
        vars2.put("promotion", new TTest.Quota(8L, 8L, 3));
        vars2.put("product", new TTest.Quota(9L, 9L, 3));
        runWeb("W6 content-form 三元+@{}（content 非空 → update/7）",
            "<form th:action=\"${content != null} ? @{/admin/store/content/update/{id}(id=${content.id})} : @{/admin/store/content/save}\" method=\"post\">x</form>", vars2);
        runWeb("W7 promotion-form 三元+@{}（promotion 非空 → update/8）",
            "<form th:action=\"${promotion != null} ? @{/admin/store/promotion/update/{id}(id=${promotion.id})} : @{/admin/store/promotion/save}\" method=\"post\">x</form>", vars2);
        runWeb("W8 商户 product-form 三元+@{}（product 非空 → update/9）",
            "<form th:action=\"${product.id != null} ? @{/merchant/products/update/{id}(id=${product.id})} : @{/merchant/products/save}\" method=\"post\">x</form>", vars2);
        // 备选写法：|...| 字面量拼接（SpEL 三元，天生惰性）
        runWeb("W11 |...|备选：content 缺失",
            "<form th:action=\"|${content != null ? '/admin/store/content/update/' + content.id : '/admin/store/content/save'}|\" method=\"post\">x</form>", vars);
        runWeb("W12 |...|备选：content 非空",
            "<form th:action=\"|${content != null ? '/admin/store/content/update/' + content.id : '/admin/store/content/save'}|\" method=\"post\">x</form>", vars2);

        // 空数据边界
        Map<String, Object> vars3 = new HashMap<>();
        vars3.put("quotas", List.of());
        vars3.put("stores", List.of());
        vars3.put("factoryNames", new LinkedHashMap<>());
        vars3.put("tryonQuotaMap", new LinkedHashMap<>());
        vars3.put("modelQuotaMap", new LinkedHashMap<>());
        runWeb("W9 全空数据 Map查找",
            "<div th:each=\"q : ${quotas}\"><span th:text=\"${factoryNames[q.factoryId] ?: '-'}\">x</span></div>", vars3);
        runWeb("W10 全空数据 Map+安全导航",
            "<div th:each=\"s : ${stores}\"><span th:text=\"${tryonQuotaMap[s.id]?.balance ?: 0}\">x</span></div>", vars3);

        // decoration-home 同款表达式（含 classappend 条件 + ?.status 比较）
        Map<String, Object> vars4 = new HashMap<>();
        vars4.put("stores", List.of(new TTest.Store(1L, "门店一"), new TTest.Store(2L, "门店二")));
        Map<Long, TTest.Decoration> decorationMap = new LinkedHashMap<>();
        decorationMap.put(1L, new TTest.Decoration(1L, 1L, "新春模板", "#2563EB", "PUBLISHED"));
        vars4.put("decorationMap", decorationMap);
        runWeb("W13 decoration-home 全套表达式（有装修+无装修）",
            "<div th:each=\"s : ${stores}\">"
            + "<span th:text=\"${decorationMap[s.id]?.templateName ?: '未设置'}\">t</span>"
            + "<span th:if=\"${decorationMap[s.id] != null}\" th:style=\"'background:' + ${decorationMap[s.id].primaryColor}\" th:text=\"${decorationMap[s.id].primaryColor}\">c</span>"
            + "<span th:classappend=\"${decorationMap[s.id]?.status == 'PUBLISHED'} ? 'bg-success' : 'bg-secondary'\" th:text=\"${decorationMap[s.id]?.status ?: 'NONE'}\">s</span>"
            + "</div>", vars4);

        // saas-dashboard 同款表达式（有额度+无额度）
        Map<String, Object> vars5 = new HashMap<>();
        vars5.put("factories", List.of(new TTest.Factory(1L, "商家A"), new TTest.Factory(2L, "商家B")));
        Map<Long, TTest.Quota> tqm = new LinkedHashMap<>();
        tqm.put(1L, new TTest.Quota(1L, 1L, 100));
        vars5.put("tryonQuotaMap", tqm);
        vars5.put("modelQuotaMap", new LinkedHashMap<>());
        runWeb("W14 saas-dashboard 额度格（有额度+无额度）",
            "<div th:each=\"f : ${factories}\">"
            + "<span th:if=\"${tryonQuotaMap[f.id] != null}\" th:with=\"q=${tryonQuotaMap[f.id]}\"><span th:text=\"${q.balance}\">0</span></span>"
            + "<span th:unless=\"${tryonQuotaMap[f.id] != null}\">-</span>"
            + "<span th:if=\"${modelQuotaMap[f.id] != null}\" th:with=\"q=${modelQuotaMap[f.id]}\"><span th:text=\"${q.balance}\">0</span></span>"
            + "<span th:unless=\"${modelQuotaMap[f.id] != null}\">-</span>"
            + "</div>", vars5);
    }
}
