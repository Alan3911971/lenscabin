import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.FileTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** GEO 模板离线渲染校验：prefix=classpath:/templates/merchant/，模板名 ai/geo-xxx。
 *  离线无 ServletContext，layout 里的 @{...} 上下文相对链接无法解析，故预处理剔除 layout 引用，
 *  只验证「GEO 自身片段 + geo-frag」是否被 Thymeleaf 吞字符。 */
public class _ThyCheckGeo {
    public static void main(String[] args) throws Exception {
        Path src = Paths.get(args[0]);
        Path tmp = Paths.get(args[1]);
        if (!Files.exists(tmp)) Files.createDirectories(tmp);
        // 复制 geo-frag（同样剔除 layout 引用）
        String frag = new String(Files.readAllBytes(src.resolve("ai/geo-frag.html")), StandardCharsets.UTF_8);
        Files.createDirectories(tmp.resolve("ai"));
        Files.write(tmp.resolve("ai/geo-frag.html"), frag.replaceAll("th:replace=\"~\\{layout[^\"]*\"", "").getBytes(StandardCharsets.UTF_8));

        SpringTemplateEngine engine = new SpringTemplateEngine();
        FileTemplateResolver r = new FileTemplateResolver();
        r.setPrefix(tmp.toString() + "/");
        r.setSuffix(".html");
        r.setTemplateMode(TemplateMode.HTML);
        r.setCharacterEncoding("UTF-8");
        r.setCacheable(false);
        engine.setTemplateResolver(r);

        String[] keys = {"loadOverview", "loadQuestions", "loadSources", "loadKnowledge", "loadRuns",
                "loadLeads", "loadDiagnose", "function load", "fetch(", "/merchant/api/geo/", "gnav(", "pollRuns"};
        for (int k = 2; k < args.length; k++) {
            String name = args[k];
            String raw = new String(Files.readAllBytes(src.resolve(name + ".html")), StandardCharsets.UTF_8);
            String cleaned = raw.replaceAll("th:replace=\"~\\{layout[^\"]*\"", "");
            Files.write(tmp.resolve(name + ".html"), cleaned.getBytes(StandardCharsets.UTF_8));
            String out;
            try {
                out = engine.process(name, new Context());
            } catch (Exception e) {
                System.out.println("!! " + name + " 渲染异常: " + String.valueOf(e.getMessage()).split("\n")[0]);
                continue;
            }
            int lost = 0; StringBuilder sb = new StringBuilder();
            for (String key : keys) {
                if (cleaned.contains(key) && !out.contains(key)) { lost++; sb.append(" LOST:").append(key); }
            }
            System.out.println("== " + name + " IN=" + cleaned.length() + " OUT=" + out.length()
                    + " 差=" + (out.length() - cleaned.length()) + (lost > 0 ? sb.toString() : " [OK 无丢失]"));
        }
        System.out.println("THY_GEO_DONE");
    }
}
