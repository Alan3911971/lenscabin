package com.lenscabin.ai.agent;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 商品命名硬规则（2026-12-08）
 *
 * <p>用户口径：镜架/太阳镜/儿童镜等商品名称一律「型号 + 编号」，如 `1807 C7-1`、
 * `CP-201 C01-17`；不加品牌、材质、框型、颜色等描述词；货号用连字符
 * （`1807-C7-1`）。颜色进 color，同型号同编号的多色合并。</p>
 *
 * <p>这里做的是<b>输出侧的确定性兜底</b>：即使模型把名称写成
 * 「肖邦 CP-201 纯钛全框女士镜框」，只要 model/code 字段拿到了，也会被纠正为
 * 「CP-201 C01」；模型只给了 productNo 时，从货号拆型号与编号。</p>
 */
public final class ProductNamingRule {

    /** 型号：字母开头 + 数字，允许内部连字符，如 CP-201、1807、TR-88051、YZ1007；不吞编号后缀。 */
    private static final Pattern MODEL_PATTERN =
            Pattern.compile("([A-Za-z]{1,8}-?[0-9]{2,6})");

    /** 已经是「型号 编号」的干净名称。 */
    private static final Pattern CLEAN_NAME_PATTERN =
            Pattern.compile("^([A-Za-z0-9][A-Za-z0-9\\-]*)\\s+([A-Za-z0-9][A-Za-z0-9\\-]*(?:\\.[A-Za-z0-9]+)?)$");

    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fa5]");

    private ProductNamingRule() {
    }

    /**
     * @return 长度为 4 的数组：{name, productNo, model, code}
     */
    public static String[] apply(String model, String code, String name, String productNo) {
        String m = trim(model);
        String c = trim(code);
        String n = trim(name);
        String no = trim(productNo);

        // 1) 名称本身已是「型号 编号」，直接拆
        if (m.isEmpty() || c.isEmpty()) {
            Matcher clean = CLEAN_NAME_PATTERN.matcher(n);
            if (clean.matches()) {
                if (m.isEmpty()) m = clean.group(1);
                if (c.isEmpty()) c = clean.group(2);
            }
        }

        // 2) 从货号拆：CP-201-C01-17 → 型号 CP-201、编号 C01-17
        if (!no.isEmpty() && (m.isEmpty() || c.isEmpty())) {
            String[] fromNo = splitProductNo(no, m);
            if (m.isEmpty()) m = fromNo[0];
            if (c.isEmpty()) c = fromNo[1];
        }

        // 3) 从名称里抓型号（品牌/材质描述不影响）
        if (m.isEmpty() && !n.isEmpty()) {
            Matcher mm = MODEL_PATTERN.matcher(n);
            if (mm.find()) m = mm.group(1);
        }

        // 4) 名称去掉型号后如果紧跟一段纯编号，补成 code
        if (!m.isEmpty() && c.isEmpty() && !n.isEmpty()) {
            int idx = n.indexOf(m);
            if (idx >= 0) {
                String rest = n.substring(idx + m.length()).trim();
                if (rest.matches("[A-Za-z0-9][A-Za-z0-9\\-]*(?:\\.[A-Za-z0-9]+)?")) {
                    c = rest;
                } else {
                    Matcher cm = Pattern.compile("^([A-Za-z]?[0-9]{1,4}(?:-[A-Za-z0-9]+)*)").matcher(rest);
                    if (cm.find()) c = cm.group(1);
                }
            }
        }

        // 5) 拼回唯一合法形态；没有编号就只保留型号（绝不拿描述词顶替）
        if (!m.isEmpty() && !c.isEmpty()) {
            n = m + " " + c;
            no = m + "-" + c;
        } else if (!m.isEmpty()) {
            n = m;
            if (no.isEmpty()) no = m;
        }

        return new String[]{n, no, m, c};
    }

    private static String[] splitProductNo(String productNo, String knownModel) {
        String no = productNo.trim();
        if (!knownModel.isEmpty() && no.startsWith(knownModel + "-")
                && no.length() > knownModel.length() + 1) {
            return new String[]{knownModel, no.substring(knownModel.length() + 1)};
        }
        Matcher mm = MODEL_PATTERN.matcher(no);
        if (mm.find()) {
            String model = mm.group(1);
            String rest = no.substring(mm.end());
            if (rest.startsWith("-")) rest = rest.substring(1);
            if (!rest.isEmpty() && rest.matches("[A-Za-z0-9][A-Za-z0-9\\-]*(?:\\.[A-Za-z0-9]+)?")) {
                return new String[]{model, rest};
            }
            return new String[]{model, ""};
        }
        return new String[]{"", ""};
    }

    /** 名称里是否还有中文描述词（说明没按「型号+编号」输出）。 */
    public static boolean hasDescriptionWords(String name) {
        return name != null && CJK.matcher(name).find();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
