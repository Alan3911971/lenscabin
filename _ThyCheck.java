import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 离线 Thymeleaf 渲染校验：静态预览页不经过 Thymeleaf，吞字符类问题只有这里能发现。
 *  只渲染 AI_CENTER_TOGGLE 注入片段（全文含 th:replace="~{layout}" 需 layout 模板，离线跑不了）。 */
public class _ThyCheck {
    static final String START = "<!-- AI_CENTER_TOGGLE_START -->";
    static final String END = "<!-- AI_CENTER_TOGGLE_END -->";

    public static void main(String[] args) throws Exception {
        SpringTemplateEngine engine = new SpringTemplateEngine();
        StringTemplateResolver resolver = new StringTemplateResolver();
        resolver.setTemplateMode(TemplateMode.HTML);
        engine.setTemplateResolver(resolver);

        for (String f : args) {
            String tpl = new String(Files.readAllBytes(Paths.get(f)), StandardCharsets.UTF_8);
            int i = tpl.indexOf(START), j = tpl.indexOf(END);
            String frag;
            if (i >= 0 && j > i) {
                frag = tpl.substring(i, j + END.length());
            } else {
                System.out.println("== " + f + " (无注入标记，渲染全文)");
                frag = tpl;
            }
            String wrapped = "<!DOCTYPE html>\n<html><body>\n" + frag + "\n</body></html>";
            String out;
            try {
                out = engine.process(wrapped, new Context());
            } catch (Exception e) {
                System.out.println("!! " + f + " 渲染异常: " + e.getMessage().split("\n")[0]);
                continue;
            }
            System.out.println("== " + f);
            System.out.println("   片段 IN=" + frag.length() + "  渲染后 OUT=" + out.length()
                    + "  差=" + (out.length() - frag.length()));
            String[] keys = {"map.push", "renderMembers", "renderBinds", "renderStats",
                    "function load", "AI_CENTER_TOGGLE_END", "restoreDemo", "renderSched",
                    "fillRoles", "bindPageButtons"};
            for (String k : keys) {
                if (frag.contains(k)) {
                    System.out.println("   " + k + " : 原文有 -> 渲染后 "
                            + (out.contains(k) ? "在 [OK]" : "丢失 [LOST]"));
                }
            }
            int lost = Math.abs(out.length() - frag.length());
            if (lost > frag.length() / 10) {
                System.out.println("   [WARN] 长度差异超过 10%，可能被 Thymeleaf 吞掉内容");
            }
        }
        System.out.println("THY_CHECK_DONE");
    }
}
