package com.lenscabin.merchant.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.regex.Pattern;

/**
 * App 接口的对外错误文案出口（2026-11-15 新建）。
 *
 * <p><b>为什么需要它</b>：App 端的 catch 一律 {@code return fail(e.getMessage())}，一旦底层抛的是
 * 技术异常（JDBC 类型转换、NullPointer、SQL 语法），店员的手机屏上就会出现
 * {@code class [B cannot be cast to class java.lang.Number (...)} 这样的原文 —— 2026-11-15 真机
 * 在「Agent 营销管理」屏上实测到。对店员无意义，还泄露内部实现。
 *
 * <p><b>规则</b>：
 * <ul>
 *   <li>业务中文提示（如「登录态缺失门店」「该角色不允许操作」）原样透出 —— 这类消息是给人看的；</li>
 *   <li>技术异常一律替换为 {@code fallback}（每屏一句人话），原始堆栈只进服务端日志。</li>
 * </ul>
 *
 * <p>判据：长度 ≤ 40、不含 java/包名/类名/Exception/null/表名等痕迹、以中文为主。
 * 这条判据宁可保守（多降级成兜底文案），也不要再让技术原文上屏。
 */
public final class AppErrorText {

    private static final Logger log = LoggerFactory.getLogger(AppErrorText.class);

    /** 纯人话：中文为主，允许数字、标点、少量英文（如 GEO/App） */
    private static final Pattern HUMAN = Pattern.compile("^[\\u4e00-\\u9fa5A-Za-z0-9（）()、，。：:；;\\-_/·\\s]{1,40}$");

    /** 技术痕迹黑名单：命中任意一个就不透出 */
    private static final String[] TECH_MARKS = {
            "java.", "javax.", "org.", "com.", "class ", "Exception", "Error", "null",
            "cannot", "Cannot", "cast", "SQL", "sql", "lc_", "SELECT", "UPDATE", "DELETE"
    };

    private AppErrorText() {
    }

    /**
     * @param e        捕获到的异常（可为 null）
     * @param screen   屏名，只用于日志定位
     * @param fallback 人话兜底文案，例如「成员列表读取失败，请稍后重试」
     */
    public static String safe(Throwable e, String screen, String fallback) {
        if (e != null) {
            log.warn("[app] {} 读取失败：{}", screen, e.toString(), e);
        }
        String m = e == null ? null : e.getMessage();
        if (m == null) {
            return fallback;
        }
        m = m.trim();
        if (m.isEmpty() || m.length() > 40 || !HUMAN.matcher(m).matches()) {
            return fallback;
        }
        for (String k : TECH_MARKS) {
            if (m.contains(k)) {
                return fallback;
            }
        }
        return m;
    }
}
