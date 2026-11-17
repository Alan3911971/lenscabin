package com.lenscabin.merchant.support;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 店员端 App 数字员工能力目录（2026-11-17 新建，v1.1 最终口径）。
 *
 * <p><b>为什么要有这张表</b>：App 不能「界面比能力大」。卡片能不能点、
 * 点了是真对话还是跳只读屏、哪些岗位压根没接入，全以这里为唯一权威：
 * 后端按 kind 决定 submit 行为，前端按 kind 决定卡片交互。
 *
 * <p>四类能力：
 * <ul>
 *   <li>{@link Kind#ORDER} —— 智能开单走原有 /ai/text + /ai/confirm，本目录只收录不调用；</li>
 *   <li>{@link Kind#ENGINE} —— 有 Profile 与执行引擎，走 {@code DigitalEmployeeService.submit()}；</li>
 *   <li>{@link Kind#REDIRECT} —— App 没有任务下达能力，只能跳到本店只读屏看真数据；</li>
 *   <li>{@link Kind#UNAVAILABLE} —— App 端尚未接入，卡片置灰去电脑端。</li>
 * </ul>
 *
 * <p><b>刻意不做的事</b>：不给无引擎岗位编一个通用 LLM 对话。那类岗位没有工具、没有产出表，
 * 模型只会凭空说「已帮你分析/发送」，正是本屏头注记录过的事故。
 * TECH 在后端保留 ENGINE 能力（redirectScreen=techop 供前端只读入口使用），
 * 但本期前端TECH卡片按只读重定向呈现，不进会话屏。
 *
 * <p>本类只声明能力，不查库、不调模型，无副作用。
 */
@Component
public final class AppAgentCatalog {

    public AppAgentCatalog() {
    }

    /** 能力类别 */
    public enum Kind {
        /** 走原开单链路，新端点拒绝 */
        ORDER,
        /** 有执行引擎，可提交任务 */
        ENGINE,
        /** 不进会话屏，跳只读屏 */
        REDIRECT,
        /** App 端未接入 */
        UNAVAILABLE
    }

    /** 一个 Agent 的声明式规格 */
    public static final class AgentSpec {
        private final String code;
        private final String label;
        private final Kind kind;
        private final String redirectScreen;
        private final String notice;

        public AgentSpec(String code, String label, Kind kind, String redirectScreen, String notice) {
            this.code = code;
            this.label = label;
            this.kind = kind;
            this.redirectScreen = redirectScreen;
            this.notice = notice;
        }

        public String getCode() {
            return code;
        }

        public String getLabel() {
            return label;
        }

        public Kind getKind() {
            return kind;
        }

        public String getRedirectScreen() {
            return redirectScreen;
        }

        public String getNotice() {
            return notice;
        }
    }

    private static final String NOT_AVAILABLE = "该岗位在 App 端尚未接入，请到电脑端使用";

    private static final List<AgentSpec> SPECS = build();

    private static List<AgentSpec> build() {
        List<AgentSpec> list = new ArrayList<>();

        // 1. 开单：目录收录，前端与新端点都不走它
        list.add(new AgentSpec("ORDER", "智能开单", Kind.ORDER, "",
                "智能开单请走原有开单会话"));

        // 2. 有执行引擎：复用公共引擎，异步任务 + 轮询
        list.add(new AgentSpec("CHIEF", "总管家", Kind.ENGINE, "", ""));
        list.add(new AgentSpec("MARKETING", "营销推广", Kind.ENGINE, "", ""));
        list.add(new AgentSpec("OPERATIONS", "智能运营官", Kind.ENGINE, "", ""));
        list.add(new AgentSpec("CONCIERGE", "会员关怀", Kind.ENGINE, "", ""));
        list.add(new AgentSpec("GOODS", "进销存", Kind.ENGINE, "", ""));
        list.add(new AgentSpec("SERVICE", "业务客服", Kind.ENGINE, "", ""));
        list.add(new AgentSpec("DATA", "数据运营", Kind.ENGINE, "", ""));
        // 2026-11-18：TECH 从 ENGINE 改为 REDIRECT（QA 发现 1）。
        //   原来后端标 ENGINE、前端标 REDIRECT，两边不一致 ⇒ 直接 POST /ai/agent/chat
        //   传 agentCode=TECH 会真的建一个技术体检任务（消耗额度、且与本 notice 自相矛盾，
        //   也违反「技术运维在手机端不开放入口」的既有产品决策 s-techop）。
        //   改为 REDIRECT 后：前后端口径一致，直调接口只返回 CAPABILITY_REDIRECT、
        //   不带 taskId、零模型调用零扣费；将来产品要放开时改回 ENGINE 即可。
        list.add(new AgentSpec("TECH", "技术运维", Kind.REDIRECT, "techop",
                "技术运维在 App 端只提供只读巡检视图，变更与发布请到电脑端"));

        // 3. 无引擎但有本店真数据可看：只跳只读屏，零模型调用
        list.add(new AgentSpec("CONTENT", "内容创作", Kind.REDIRECT, "monitor",
                "内容创作在 App 端提供只读「内容监测」，任务下达请到电脑端"));
        list.add(new AgentSpec("GEO", "GEO优化", Kind.REDIRECT, "ai",
                "GEO 巡检在 App 端只提供只读报告，优化任务请到电脑端"));
        list.add(new AgentSpec("WECHAT", "微信营销", Kind.REDIRECT, "wxagent",
                "微信营销在 App 端只提供只读数据，群发任务请到电脑端"));
        list.add(new AgentSpec("WXWORK", "企业微信", Kind.REDIRECT, "wxagent",
                "企业微信在 App 端可查看客户数据，运营任务请到电脑端"));

        // 4. 尚未接入：置灰 + 实话
        list.add(new AgentSpec("FINANCE", "财务助手", Kind.UNAVAILABLE, "", NOT_AVAILABLE));
        list.add(new AgentSpec("HR", "人事助手", Kind.UNAVAILABLE, "", NOT_AVAILABLE));
        return Collections.unmodifiableList(list);
    }

    /** 全部受支持岗位（不可修改），顺序即展示顺序 */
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
