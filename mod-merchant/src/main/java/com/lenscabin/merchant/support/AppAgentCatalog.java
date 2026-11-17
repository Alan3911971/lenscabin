package com.lenscabin.merchant.support;

import com.lenscabin.merchant.security.RequireAppRole;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 店员端 App 可用数字员工白名单（2026-11-17 新建）。
 *
 * <p><b>为什么单独建一份，不直接读 {@code DigitalEmployeeService.Profile}</b>：
 * Profile 只覆盖 9 个有执行引擎的岗位；App 还要额外暴露 6 个「只出建议文本」的岗位
 * （CONTENT/GEO/WECHAT/WXWORK/FINANCE/HR）。两处口径必须有一个唯一权威，
 * 否则「前端卡片能点、后端说不认识」会反复出现。本类就是这个权威：
 * 前端渲染与后端 {@code /ai/agent/chat} 都按这份清单校验。
 *
 * <p>两种运行模式：
 * <ul>
 *   <li>{@link Mode#ENGINE} —— 有 {@code Profile}，走 {@code DigitalEmployeeService.submit()}，
 *       复用已经上线的执行引擎与任务轨迹；</li>
 *   <li>{@link Mode#LITE_CHAT} —— 没有引擎，用固定人设 systemPrompt + 模型单轮对话，
 *       只返回建议文本。<b>不执行工具、不产生真实业务动作</b>，答案里不得声称已发送/已建单。</li>
 * </ul>
 *
 * <p>本类只声明「有哪些、怎么跑」，不查库、不调模型，无副作用。
 */
@Component
public final class AppAgentCatalog {

    public AppAgentCatalog() {
    }

    /** 运行模式 */
    public enum Mode {
        /** 有执行引擎：复用公共引擎 submit() */
        ENGINE,
        /** 无引擎：固定人设 + 单轮文本对话 */
        LITE_CHAT
    }

    /** 一个 Agent 的声明式规格 */
    public static final class AgentSpec {
        private final String code;
        private final String label;
        private final Mode mode;
        private final String systemPrompt;
        private final RequireAppRole.Level minRole;

        public AgentSpec(String code, String label, Mode mode, String systemPrompt,
                         RequireAppRole.Level minRole) {
            this.code = code;
            this.label = label;
            this.mode = mode;
            this.systemPrompt = systemPrompt;
            this.minRole = minRole;
        }

        public String getCode() {
            return code;
        }

        public String getLabel() {
            return label;
        }

        public Mode getMode() {
            return mode;
        }

        public String getSystemPrompt() {
            return systemPrompt;
        }

        public RequireAppRole.Level getMinRole() {
            return minRole;
        }
    }

    /** 无引擎岗位的统一人设后缀：把「只给建议、不做事」写进 system，而不是靠前端提示 */
    private static final String NO_ACTION =
            "你只提供建议文本，不执行发送短信、发微信、发券、建单、发布内容等真实动作；"
                    + "不得声称已经发送、已经建单或已经发布。涉及执行时只给出建议文案，并提示需要到电脑端确认。";

    private static final List<AgentSpec> SPECS = build();

    private static List<AgentSpec> build() {
        List<AgentSpec> list = new ArrayList<>();
        RequireAppRole.Level op = RequireAppRole.Level.OPERATOR;

        // ── 9 个有执行引擎的岗位：systemPrompt 仅作说明，实际人设由引擎内部 Profile 决定 ──
        list.add(new AgentSpec("CHIEF", "总管家", Mode.ENGINE, "把一句话拆给专业同事并汇总。", op));
        list.add(new AgentSpec("MARKETING", "营销推广", Mode.ENGINE, "圈人、出方案、生成待确认发送单。", op));
        list.add(new AgentSpec("OPERATIONS", "智能运营官", Mode.ENGINE, "只读经营数据，诊断问题并给建议。", op));
        list.add(new AgentSpec("CONCIERGE", "会员关怀", Mode.ENGINE, "找该联系的老客并起草关怀话术，不代发。", op));
        list.add(new AgentSpec("ORDER", "智能开单", Mode.ENGINE, "识别验光信息并生成开单草稿。", op));
        list.add(new AgentSpec("GOODS", "进销存", Mode.ENGINE, "查库存、给补货建议、排查批次异常。", op));
        list.add(new AgentSpec("SERVICE", "业务客服", Mode.ENGINE, "退款与补偿话术草案，不代执行。", op));
        list.add(new AgentSpec("DATA", "数据运营", Mode.ENGINE, "只读问数并给经营分析。", op));
        list.add(new AgentSpec("TECH", "技术运维", Mode.ENGINE, "只做系统体检与排障建议，不改代码、不发布。", op));

        // ── 6 个无引擎岗位：固定人设 + 单轮对话，只出文本 ──
        list.add(new AgentSpec("CONTENT", "内容创作", Mode.LITE_CHAT,
                "你是内容创作助手，帮店员写选题、脚本、朋友圈与短视频文案。" + NO_ACTION, op));
        list.add(new AgentSpec("GEO", "GEO优化", Mode.LITE_CHAT,
                "你是 GEO 优化助手，帮店员分析门店在本地搜索与推荐中的可见度并给出优化建议。" + NO_ACTION, op));
        list.add(new AgentSpec("WECHAT", "微信营销", Mode.LITE_CHAT,
                "你是微信营销助手，帮店员写朋友圈、群发与客户跟进话术。" + NO_ACTION, op));
        list.add(new AgentSpec("WXWORK", "企业微信", Mode.LITE_CHAT,
                "你是企业微信运营助手，帮店员设计客户标签、SOP 与沟通话术。" + NO_ACTION, op));
        list.add(new AgentSpec("FINANCE", "财务助手", Mode.LITE_CHAT,
                "你是财务助手，帮店员解释流水、对账口径与结算规则，只给说明不做账。" + NO_ACTION, op));
        list.add(new AgentSpec("HR", "人事助手", Mode.LITE_CHAT,
                "你是人事助手，帮店长写排班建议、通知与沟通话术，不改员工数据。" + NO_ACTION, op));
        return Collections.unmodifiableList(list);
    }

    /** 全部受支持岗位（不可修改），顺序即卡片展示顺序 */
    public static List<AgentSpec> all() {
        return SPECS;
    }

    /** 大小写不敏感地查规格；不支持返回 null */
    public static AgentSpec of(String code) {
        if (code == null) return null;
        String key = code.trim().toUpperCase(Locale.ROOT);
        for (AgentSpec s : SPECS) {
            if (s.code.equals(key)) return s;
        }
        return null;
    }

    /** 是否在白名单内 */
    public static boolean isSupported(String code) {
        return of(code) != null;
    }
}
