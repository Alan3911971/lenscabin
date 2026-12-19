import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.FileTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.regex.Pattern;

/** 模型配置页（admin/volc-accounts.html）离线渲染校验。
 *  离线无 ServletContext，layout 的 @{} 与 th:replace=layout 无法解析，预处理剔除 layout 引用、
 *  并将 @{} 上下文链接替换为静态串，只验证「自身片段」是否被 Thymeleaf 吞字符 / 裸 [[ 泄漏。 */
public class _ThyCheckAdmin {
    public static void main(String[] args) throws Exception {
        Path src = Paths.get(args[0]);
        Path tmp = Paths.get(args[1]);
        if (!Files.exists(tmp)) Files.createDirectories(tmp);
        Files.createDirectories(tmp.resolve("admin"));
        // 复制 layout（剔除其内部引用的其它模板片段属性，仅保证 head/sidebar/header/scripts 片段可解析）
        String layout = new String(Files.readAllBytes(src.resolve("admin/layout.html")), StandardCharsets.UTF_8);
        Files.write(tmp.resolve("admin/layout.html"), layout.getBytes(StandardCharsets.UTF_8));

        SpringTemplateEngine engine = new SpringTemplateEngine();
        FileTemplateResolver r = new FileTemplateResolver();
        r.setPrefix(tmp.toString() + "/");
        r.setSuffix(".html");
        r.setTemplateMode(TemplateMode.HTML);
        r.setCharacterEncoding("UTF-8");
        r.setCacheable(false);
        engine.setTemplateResolver(r);

        String name = "admin/volc-accounts";
        String raw = new String(Files.readAllBytes(src.resolve("admin/volc-accounts.html")), StandardCharsets.UTF_8);
        // 剔除 layout 引用，@{} 换成静态路径
        String cleaned = raw
                .replaceAll("th:replace=\"~\\{admin/layout[^\"]*\"", "")
                .replaceAll("@\\{(/admin/[^}]*)\\|", "'$1' + ");
        cleaned = cleaned.replaceAll("@\\{([^}]*)\\|([^}]*)\\}", "$2");
        cleaned = cleaned.replaceAll("@\\{([^}]*)\\}", "/admin/x");
        Files.write(tmp.resolve("admin/volc-accounts.html"), cleaned.getBytes(StandardCharsets.UTF_8));

        // 裸 [[ 检查（含注释）：Thymeleaf 会吞掉 [[...]]，必须不存在
        Pattern naked = Pattern.compile("\\[\\[");
        if (naked.matcher(cleaned).find()) {
            System.out.println("!! 发现裸 [[ 泄漏（会被 Thymeleaf 吞字符）: " + name);
        } else {
            System.out.println("OK 无裸 [[");
        }

        String out;
        Context ctx = new Context();
        ctx.setVariable("pageTitle", "模型配置");
        ctx.setVariable("success", null);
        ctx.setVariable("error", null);
        ctx.setVariable("activeAccount", null);
        ctx.setVariable("accounts", java.util.Collections.emptyList());
        try {
            out = engine.process(name, ctx);
        } catch (Exception e) {
            System.out.println("!! " + name + " 渲染异常: " + String.valueOf(e.getMessage()).split("\n")[0]);
            Throwable t = e;
            while (t.getCause() != null && t.getCause() != t) t = t.getCause();
            System.out.println("ROOT: " + t.toString());
            for (StackTraceElement el : t.getStackTrace()) {
                if (el.toString().contains("volc-accounts.html")) { System.out.println("AT: " + el.toString()); break; }
            }
            System.out.println("THY_ADMIN_DONE");
            return;
        }
        String[] keys = {"providerGrid", "saveProviders", "loadProviders", "defaultProviders", "addProviderCard",
                "removeProviderCard", "onSelectProvider", "providers/save", "providerActive",
                "confirmSwitch", "confirmDisable", "confirmDelete", "refresh-balance"};
        int lost = 0; StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (cleaned.contains(k) && !out.contains(k)) { lost++; sb.append(" LOST:").append(k); }
        }
        System.out.println("== " + name + " IN=" + cleaned.length() + " OUT=" + out.length()
                + " 差=" + (out.length() - cleaned.length()) + (lost > 0 ? sb.toString() : " [OK 无丢失]"));
        System.out.println("THY_ADMIN_DONE");
    }
}
