/*
 * 配置页离线渲染校验（P2）——不启 Spring、不连库，直接拿打包进 jar 的真实模板跑一遍 Thymeleaf。
 *
 * 为什么需要它：th:_verify_saas_config_template.py 只做文本结构校验（标签配对、片段引用），
 * 证明不了「模板表达式在运行时可求值」。结构校验全过、上线仍 500 的情况是存在的。
 *
 * 用法（Windows Git Bash）：
 *   1) 解包待发 jar：python -c "import zipfile;zipfile.ZipFile('mod-admin/target/mod-admin-1.0.0-SNAPSHOT.jar').extractall('_tmp_verify/admp2')"
 *   2) 复制模板并消除非 Web 上下文无法求值的表达式：
 *      @{...} 链接表达式 -> 字符串字面量；~{admin/layout :: *} -> th:if="${false}"（layout 依赖 session，与本次改动无关）
 *   3) javac -encoding UTF-8 -cp "_tmp_verify/admp2/BOOT-INF/classes;_tmp_verify/admp2/BOOT-INF/lib/*"  *          -d _tmp_verify/admp2out _tools/render_check_saas_config.java
 *      java -Dfile.encoding=UTF-8 -cp "_tmp_verify/admp2out;_tmp_verify/admp2/BOOT-INF/classes;_tmp_verify/admp2/BOOT-INF/lib/*" RenderCheck
 *
 * 断言口径：
 *   HAS_GOV_CARD / HAS_VOLC_GATE / HAS_PARAM_BLOCK / HAS_DRAFT_BADGE / HAS_RUNTIME_NOTE 为 true
 *   OCC_<key>=2 表示单行内「说明 + 键名」各一次（重复渲染会是 4 次）
 *   RAW_SECRET_LEAK=1 表示密钥原文只出现在 hidden（secret-raw）里，可见框保持掩码
 */
import com.lenscabin.common.entity.SaasConfig;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 离线渲染校验：用打包进 jar 的真实模板 + 真实 Thymeleaf 引擎渲染一次配置页，
 * 断言 P2 新增区块与草稿徽标真的出现，且草稿键没有被重复渲染。
 * 不启 Spring 容器、不连数据库，只验证「模板语法 + 表达式求值」。
 */
public class RenderCheck {

    static SaasConfig cfg(String k, String v, String d) {
        SaasConfig c = new SaasConfig();
        c.setConfigKey(k);
        c.setConfigValue(v);
        c.setDescription(d);
        return c;
    }

    public static void main(String[] args) throws Exception {
        FileTemplateResolver r = new FileTemplateResolver();
        r.setPrefix("_tmp_verify/tpl/");
        r.setSuffix(".html");
        r.setCharacterEncoding("UTF-8");
        r.setCacheable(false);
        SpringTemplateEngine e = new SpringTemplateEngine();
        e.setTemplateResolver(r);

        Map<String, Map<String, SaasConfig>> groups = new LinkedHashMap<>();

        Map<String, SaasConfig> gov = new LinkedHashMap<>();
        gov.put("tryon.candidates.json", cfg("tryon.candidates.json",
                "[{\"order\":1,\"provider\":\"zhiyun\",\"code\":\"Doubao-seedream-4.5\",\"keyRef\":\"tryon.zy.cand1.key\",\"enabled\":true,\"verified\":true},{\"order\":2,\"provider\":\"zhiyun\",\"code\":\"Doubao-seedream-4.0\",\"keyRef\":\"tryon.zy.cand2.key\",\"enabled\":true,\"verified\":true}]",
                "B2 智云试戴候选梯队（P3 双图实测 verified=true；S2 接读前存而不生效）"));
        gov.put("tryon.zy.cand1.key", cfg("tryon.zy.cand1.key", "******Xp9pC", "智云试戴候选1 key"));
        gov.put("tryon.zy.cand2.key", cfg("tryon.zy.cand2.key", "******NdOKm", "智云试戴候选2 key"));
        gov.put("volc.tryon.ark.enabled", cfg("volc.tryon.ark.enabled", "false", "试戴备块(火山ARK)启用门禁，默认 false"));
        gov.put("tryon.standby.enabled", cfg("tryon.standby.enabled", "", "试戴主备治理总开关，默认 false=恒走主"));
        gov.put("tryon.standby.faildownThreshold", cfg("tryon.standby.faildownThreshold", "", "试戴连续可降级失败达此数转备(初值2)"));
        gov.put("tryon.standby.minStandbySeconds", cfg("tryon.standby.minStandbySeconds", "", "试戴回主冷却秒数(初值180，不约束切备)"));
        groups.put("试戴主备治理", gov);

        Map<String, SaasConfig> hs = new LinkedHashMap<>();
        hs.put("huoshan.ark_api_key", cfg("huoshan.ark_api_key", "******abcd", "火山方舟 Bearer Key"));
        hs.put("huoshan.ark_model", cfg("huoshan.ark_model", "doubao-seededit", "试戴模型"));
        groups.put("火山引擎", hs);

        Map<String, SaasConfig> ai = new LinkedHashMap<>();
        ai.put("ai.omniroute.model", cfg("ai.omniroute.model", "doubao-seed-2-1-turbo-260628", "文本对话模型"));
        ai.put("ai.brand.name", cfg("ai.brand.name", "视界眼镜", "品牌名"));
        groups.put("AI配置", ai);

        Map<String, SaasConfig> q = new LinkedHashMap<>();
        q.put("quota.store.tryon", cfg("quota.store.tryon", "600", "门店试戴额度"));
        groups.put("额度配置", q);

        Context c = new Context(Locale.CHINA);
        c.setVariable("groups", groups);
        Map<String, String> raw = new HashMap<>();
        raw.put("huoshan.ark_api_key", "real-secret-value");
        c.setVariable("rawValues", raw);
        c.setVariable("draftKeys", new HashSet<>(Arrays.asList(
                "tryon.standby.enabled", "tryon.standby.faildownThreshold", "tryon.standby.minStandbySeconds")));
        c.setVariable("success", null);
        c.setVariable("pageTitle", "系统配置");

        // S2：候选梯队展示行（与 SaasConfigController.buildTryonLadder 同构的手工构造）
        java.util.List<Map<String, Object>> ladder = new java.util.ArrayList<>();
        java.util.Map<String, Object> r1 = new HashMap<>();
        r1.put("order", 1); r1.put("code", "Doubao-seedream-4.5"); r1.put("protocol", "ark");
        r1.put("keyRef", "tryon.zy.cand1.key"); r1.put("keyTail", "尾号 Xp9pC");
        r1.put("usable", true); r1.put("reason", "");
        ladder.add(r1);
        java.util.Map<String, Object> r2 = new HashMap<>();
        r2.put("order", 2); r2.put("code", "Doubao-seedream-4.0"); r2.put("protocol", "ark");
        r2.put("keyRef", "tryon.zy.cand2.key"); r2.put("keyTail", "未配置");
        r2.put("usable", false); r2.put("reason", "keyRef 无对应 key 行");
        ladder.add(r2);
        java.util.Map<String, Object> r4 = new HashMap<>();
        r4.put("order", 4); r4.put("code", "qwen-image-2.0-pro"); r4.put("protocol", "qwen_chat");
        r4.put("keyRef", "tryon.zy.cand2.key"); r4.put("keyTail", "尾号 NdOKm");
        r4.put("usable", false); r4.put("reason", "verified=false（未实测）");
        ladder.add(r4);
        c.setVariable("tryonLadder", ladder);

        String html = e.process("admin/saas-config", c);

        System.out.println("LEN=" + html.length());
        System.out.println("HAS_GOV_CARD=" + html.contains("试戴主备治理"));
        System.out.println("HAS_LADDER_TABLE=" + html.contains("主块候选梯队"));
        System.out.println("HAS_LADDER_CODE40=" + html.contains("Doubao-seedream-4.0"));
        System.out.println("HAS_LADDER_EXCLUDED=" + html.contains("keyRef 无对应 key 行"));
        System.out.println("HAS_CAND_KEY_ROW=" + html.contains("候选 key 凭证"));
        System.out.println("HAS_GOV_CARD=" + html.contains("试戴主备治理"));
        System.out.println("HAS_VOLC_GATE=" + html.contains("备块门禁"));
        System.out.println("HAS_PARAM_BLOCK=" + html.contains("降级与回主参数"));
        System.out.println("HAS_DRAFT_BADGE=" + html.contains("未初始化"));
        System.out.println("HAS_RUNTIME_NOTE=" + html.contains("运行时状态不在此页"));
        System.out.println("HAS_HUOSHAN_BLOCK=" + html.contains("火山 ARK 静态凭证"));
        System.out.println("HAS_QUOTA_CARD=" + html.contains("额度配置"));
        System.out.println("HAS_SECRET_RAW=" + html.contains("secret-raw"));
        // qwen_chat 协议列（2026-11-05 S2 扩展）
        System.out.println("HAS_PROTO_HEADER=" + html.contains(">协议<"));
        System.out.println("HAS_QWEN_CHAT_BADGE=" + html.contains("qwen_chat"));
        System.out.println("HAS_QWEN_NOTE=" + html.contains("input.messages"));
        // 草稿键应只在「试戴主备治理」卡渲染一次，不能被通用卡重复渲染
        System.out.println("OCC_faildownThreshold=" + (html.split("tryon.standby.faildownThreshold", -1).length - 1));
        // 密钥原文必须只出现在 hidden 里（脱敏框显示掩码）
        System.out.println("RAW_SECRET_LEAK=" + (html.split("real-secret-value", -1).length - 1));
    }
}
