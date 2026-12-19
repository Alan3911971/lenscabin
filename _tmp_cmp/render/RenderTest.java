import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import java.util.*;
import java.nio.file.*;

public class RenderTest {
    public static void main(String[] a) throws Exception {
        FileTemplateResolver r = new FileTemplateResolver();
        r.setPrefix("D:/workspace-java/lenscabin-platform/mod-merchant/src/main/resources/templates/merchant/");
        r.setSuffix(".html");
        r.setTemplateMode("HTML");
        r.setCharacterEncoding("UTF-8");
        r.setCacheable(false);
        TemplateEngine eng = new TemplateEngine();
        eng.setTemplateResolver(r);

        Context ctx = new Context();
        Map<String,Object> m = new HashMap<>();
        m.put("pageTitle","页面装修");
        List<Map<String,Object>> banners = new ArrayList<>();
        for (int i=1;i<=2;i++){ Map<String,Object> b=new HashMap<>(); b.put("id",(long)i); b.put("image","https://x/"+i+".jpg"); b.put("title","t"+i); b.put("desc","d"+i); banners.add(b); }
        m.put("banners",banners);
        m.put("shareCover","https://x/c.jpg");
        m.put("shareCoverEnabled",true);
        m.put("showHot",true); m.put("showNew",true); m.put("showRecommend",true);
        m.put("decorations", new ArrayList<>());
        m.put("current", null);
        ctx.setVariables(m);

        String out = eng.process("decorations", ctx);
        Files.write(Paths.get("D:/workspace-java/lenscabin-platform/_tmp_cmp/render/local.html"), out.getBytes("UTF-8"));
        System.out.println("body=" + count(out,"<body") + " sidebar=" + count(out,"adminSidebar") + " </head>=" + count(out,"</head>"));
    }
    static int count(String s, String k){ int c=0,i=0; while((i=s.indexOf(k,i))>=0){c++;i+=k.length();} return c; }
}
