package com.lenscabin.saas.agentcore.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import com.lenscabin.saas.agentcore.DigitalEmployeeService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 总管家的派单工具：把一句老板嘱托拆给几个专业 Bot 去跑，再把它们的真实结果带回来。
 *
 * ── 为什么要有这个工具而不是让模型写一段话 ────────────────────────────
 * 「派单」是唯一能让多个 Bot 真干活的动作。没有它时，总管家只能在答案里写
 * 「已安排营销同事跟进」—— 库里一个任务都没有，跟此前的「草稿已生成」是同一类骗术
 * （规矩 273：产出只看工具有没有被调用，不看模型怎么描述）。
 *
 * ── 为什么校验放在代码侧而不是提示词 ──────────────────────────────────
 * 模型会点名不存在的同事（凭名字现编一个 BotCode），也会把任务派给总管家自己。
 * 后者尤其危险：一层套一层，4 个 Bot 的预算能炸成几十轮。
 * 所以准入名单、深度（恒等于 1）、子单数量、总墙钟全部在代码里卡死。
 *
 * ── 这里的 reader 抽象（ChildRunner）──────────────────────────────────
 * 真正的跑人动作在 DigitalEmployeeService（要建任务行、跑引擎、落 parent_id），
 * 但工具层不该依赖 Spring 容器 —— 否则单测必须起整个上下文，等于不能测。
 * 这里把「跑一个子任务」抽象成接口，由上层注入；工具本身只做校验、限流、拼事实。
 */
@Component
public class ChiefDispatchTool implements AgentTool {

    /** 一次最多派几个子任务。再多是碎片化派工，汇总反而读不出重点 */
    public static final int MAX_SUBTASKS = 3;
    /**
     * 派单总墙钟上限 170 秒。
     *
     * 2026-11-02 实证踩过的坑：这个值一度设为 240 秒，而父任务（总管家）自身的预算
     * 只有 150 秒 —— 两个子任务跑满就把父任务的墙钟吃光，汇总那一轮根本没机会执行，
     * 父任务最后记成 FAILED，可子任务的真实结论其实全拿到了。
     * 派出去了却报失败，比不派更让人困惑。
     *
     * 现在的配比：派单 170s + 汇总与写库 70s = 父任务 240s，前端轮询上限 300s，留有余量。
     * 到点就停，剩下的子任务必须明确报「未派出」（规矩 275：不许偷偷丢掉）。
     */
    public static final long TOTAL_BUDGET_MS = 170_000L;
    /** 单个子目标的长度上限：超长目标会让子 Bot 在第一轮就把上下文吃满 */
    public static final int GOAL_MAX_CHARS = 200;
    /** 回灌给模型的子单结论片段长度。上限受引擎 2000 字截断约束：3 个子任务 × 400 字 + 明细行仍能装进词窗口 */
    public static final int ANSWER_CLIP_CHARS = 400;

    public static final String NAME = "delegate_to_bots";

    /** 解析 tasks 被写成 JSON 字符串的情形（见 tasksFromJsonString） */
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * 「跑一个子任务」的抽象。
     *
     * 由 DigitalEmployeeService 注入真实实现（落 lc_agent_task + parent_id + 跑引擎）。
     * 单元测试传桩实现，就能在不连数据库的情况下验证整个派单纪律。
     */
    public interface ChildRunner {
        ChildResult run(AgentToolContext ctx, String agentCode, String goal);
    }

    /** 子任务跑完的真实结果。全部取自执行侧，没有一个是模型自述 */
    public static class ChildResult {
        public Long taskId;
        public String agentCode;
        public String label;
        /** COMPLETED / FAILED（用任务表同一套枚举，便于前台复用渲染） */
        public String status = "FAILED";
        /** 子 Bot 的结论原文，可能为空（跑崩时） */
        public String answer;
        public String error;
        public long tokens;
        public long elapsedMs;
        /** 这个子 Bot 有没有真的产出待审单据（由上层按工具调用集合判定） */
        public boolean delivered;
        /** 本岗位的交付动作名；只读岗位为 null */
        public String deliveryTool;

        public static ChildResult fail(String agentCode, String label, String error) {
            ChildResult r = new ChildResult();
            r.agentCode = agentCode;
            r.label = label;
            r.status = "FAILED";
            r.error = error;
            return r;
        }
    }

    private ChildRunner runner;

    public void setRunner(ChildRunner runner) {
        this.runner = runner;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "把店长的目标拆给几位专业同事分头去做（营销/运营官/会员关怀/开单/进销存/客服/数据/技术），"
                + "一次调用可以派 1 到 " + MAX_SUBTASKS + " 个，多个子任务串行真实执行并各自留下任务记录。"
                + "什么时候用：目标横跨两件以上不同的活（既要看数据又要出动作）、或需要某个专业同事出草稿。"
                + "什么时候不用：一件事一个同事就能干完时不要硬拆 —— 拆单本身要花时间和钱。"
                // 2026-11-02 生产实证：模型在长上下文里写嵌套 JSON 数组会退化成 tasks:""，
                // 连着三轮原样重发（trace 里每轮只有 38 token）。解析侧已支持一行文本写法，
                // 但**不在这里告诉它，它根本不知道有这条路** —— 能力加在代码里不算加上了。
                + "tasks 写不出嵌套 JSON 时，直接写一行文本即可："
                + "\"DATA: 看近 30 天成交; MARKETING: 出老客邀约方案\"。";
    }

    @Override
    public String argsExample() {
        return "{\"tasks\":[{\"agent\":\"DATA\",\"goal\":\"看一下近 30 天的成交和客单价\"},"
                + "{\"agent\":\"MARKETING\",\"goal\":\"按上面的结论做一份老客邀约方案\"}]}"
                + " 或简写 {\"tasks\":\"DATA: 看近 30 天成交; MARKETING: 出老客邀约方案\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        if (runner == null) {
            throw new NonRetryable("派单通道未装配（服务启动顺序异常），请放弃分派，"
                    + "直接按你自己的判断输出 FINAL 并说明「未能发出子任务」");
        }
        List<Map<String, Object>> raw = extractTasks(args);
        if (raw.isEmpty()) {
            // 报错里必须给「照抄即可」的模板：2026-11-02 实证模型会原样重试同一句空参数 3 次，
            // 只描述格式的报错对它没用（它不知道该把自己写的那段换成什么）。
            String got = args == null ? "（没给参数）" : String.valueOf(args);
            throw new NonRetryable("没有解析出任何子任务。你这次传的是：" + clip(got, 120)
                    + "\n照抄下面任意一种写法（代号必须原样，不许自己编）："
                    + "\n① " + argsExample()
                    + "\n② {\"tasks\":\"DATA: 看近 30 天成交单数与客单价; MARKETING: 出一份老客邀约方案\"}"
                    + "\n可派的人只有：" + availableCodes()
                    + "\n如果确实分不出子任务，就不要再调这个工具，直接 FINAL 说明为什么不拆。");
        }
        if (raw.size() > MAX_SUBTASKS) {
            throw new NonRetryable("一次最多派 " + MAX_SUBTASKS + " 个子任务，你给了 " + raw.size()
                    + " 个。请只保留最必要的几个（把能合并的合并）后重新调用。");
        }

        List<String[]> subs = normalize(raw);
        long deadline = System.currentTimeMillis() + TOTAL_BUDGET_MS;
        // 明细与汇总分开攒：引擎会把工具返回截断到 2000 字再喂回模型，
        // 明细在前面的话，被切掉的恰好是「派成没派成」这一句 —— 那是最不能丢的一句。
        StringBuilder details = new StringBuilder();
        List<Map<String, Object>> dispatched = new ArrayList<>();
        List<String[]> skipped = new ArrayList<>();

        for (int i = 0; i < subs.size(); i++) {
            String agent = subs.get(i)[0];
            String goal = subs.get(i)[1];
            if (System.currentTimeMillis() > deadline) {
                skipped.add(subs.get(i));
                continue;
            }
            if (i > 0) {
                // 子任务是同步串行跑的，中间留一点空隙，避免连着把网关挤爆
                sleepQuietly(1500L);
            }
            ChildResult r;
            try {
                r = runner.run(ctx, agent, goal);
            } catch (Exception e) {
                // 跑子任务炸了不许吞：这条本文字要出现在派单结论里，否则难点甩给谁都不知道
                r = ChildResult.fail(agent, labelOf(agent),
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            if (r == null) {
                r = ChildResult.fail(agent, labelOf(agent), "派单通道返回空结果");
            }
            dispatched.add(toLedgerRow(r));
            details.append(renderChild(i + 1, r)).append('\n');
        }

        // 未派出的必须显式写出来 —— 悄悄丢掉会让人以为所有活都派出去了（规矩 275）
        for (String[] s : skipped) {
            details.append("· 未派出：[").append(s[0]).append("] ").append(s[1])
              .append(" —— 已超出本次派单总时限 240 秒，这位同事没被叫起来，"
                      + "你必须在结论里写明「该子任务本次未执行」\n");
        }

        // 汇总在最前：整段被截断时先保住的应当是「成功几个 / 失败几个 / 有没有出单据」
        StringBuilder sb = new StringBuilder(
                renderSummary(dispatched.size(), skipped.size(), dispatched));
        sb.append(details);
        sb.append("\n【汇总纪律】上面的数字与结论才是真的，你的总结只能引用它们；"
                + "不得补充任何工具没返回的数字，也不得把「未派出」写成已派出。");
        return sb.toString();
    }

    // ────────────────────────── 参数解析与准入 ──────────────────────────

    /**
     * 支持两种写法：{"tasks":[...]} 与单条 {"agent":...,"goal":...}。
     * 模型经常忘记包一层 tasks，这里兜住而不是把这一轮判成格式错误白白烧掉。
     */
    static List<Map<String, Object>> extractTasks(Map<String, Object> args) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (args == null) return out;
        Object v = args.get("tasks");
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                if (o instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) o;
                    out.add(m);
                }
            }
        }
        if (out.isEmpty()) {
            out.addAll(tasksFromJsonString(args.get("tasks")));
        }
        // 2026-11-02 生产实证：模型构造嵌套 JSON 数组时会退化成空串（trace 里
        // 连续 3 轮都是 {"tasks":""}，单轮输出只有 39 token）—— 它不是不想派，
        // 是写不出嵌套结构。再多的格式要求也没用，得给它一条写得出的路：一行文本。
        if (out.isEmpty()) {
            out.addAll(tasksFromPlainText(args.get("tasks")));
        }
        if (out.isEmpty()) {
            out.addAll(tasksFromPlainText(args.get("task")));
        }
        if (out.isEmpty() && (args.get("agent") != null || args.get("goal") != null)) {
            out.add(args);
        }
        return out;
    }

    /**
     * 一行文本写法：「DATA: 看近 30 天成交; MARKETING: 出邀约方案」。
     *
     * 只为兼容性存在：正常路径是 tasks 数组。这里认的是「代号 + 分隔符 + 目标」，
     * 代号必须是真存在的 Bot（认不出就整段跳过，不猜），目标为空也跳过 ——
     * 宁可报「没派出」，也不能把一句含糊的话拆成莫名其妙的子任务。
     */
    static List<Map<String, Object>> tasksFromPlainText(Object v) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!(v instanceof String)) return out;
        String s = ((String) v).trim();
        if (s.isEmpty()) return out;
        for (String part : s.split("[;；\\r\\n|]+")) {
            String seg = part.trim();
            if (seg.isEmpty()) continue;
            int sep = separatorIndex(seg);
            if (sep <= 0) continue;
            String agent = seg.substring(0, sep).trim().toUpperCase();
            String goal = seg.substring(sep + 1).trim();
            if (DigitalEmployeeService.Profile.of(agent) == null) continue;
            if (goal.isEmpty()) continue;
            Map<String, Object> m = new HashMap<>();
            m.put("agent", agent);
            m.put("goal", goal);
            out.add(m);
        }
        return out;
    }

    /** 代号与目标之间的分隔符：冒号（中英文）、破折号、空白。取最先出现的那个 */
    private static int separatorIndex(String seg) {
        int best = -1;
        for (int i = 0; i < seg.length(); i++) {
            char c = seg.charAt(i);
            if (c == ':' || c == '：' || c == '-' || c == '—' || Character.isWhitespace(c)) {
                best = i;
                break;
            }
        }
        return best;
    }

    /**
     * 模型经常把数组写成 JSON 字符串（{"tasks":"[{...}]"}），甚至整段包一层引号。
     * 直接判 tipo List 会把这轮判成格式错误，白烧一轮 —— 这里兜住。
     * 只认真正的数组，解析失败就按没有子任务处理（外面会给出明确报错）。
     */
    private static List<Map<String, Object>> tasksFromJsonString(Object v) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!(v instanceof String)) return out;
        String s = ((String) v).trim();
        if (s.length() < 3) return out;
        try {
            JsonNode arr = JSON.readTree(s);
            if (!arr.isArray()) return out;
            for (JsonNode n : arr) {
                if (n.isObject()) {
                    Map<String, Object> m = JSON.convertValue(n, Map.class);
                    out.add(m);
                }
            }
        } catch (Exception ignore) {
            // 不是合法 JSON：不猜，让它走「没有子任务」的明确报错
        }
        return out;
    }

    /**
     * 校验并去重。
     *
     * dedupe 的意义：模型会把同一件事换个说法派给两个人，钱花两遍结论还撞车；
     * 也会把完全一样的 (同事, 目标) 连着派两次。
     */
    static List<String[]> normalize(List<Map<String, Object>> raw) {
        List<String[]> subs = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> m : raw) {
            String agent = str(m.get("agent")).trim().toUpperCase();
            String goal = str(m.get("goal")).trim();
            DigitalEmployeeService.Profile p = DigitalEmployeeService.Profile.of(agent);
            if (agent.isEmpty() || p == null) {
                throw new NonRetryable("同事代号「" + agent + "」不存在。能派的只有："
                        + availableCodes() + "（代号必须原样照抄，不许自己编）");
            }
            // 深度锁死在 1 层：允许自我调用就等于允许无限递归，
            // 3 个子任务每个再派 3 个、每轮 2 分钟 —— 一次嘱托能把整晚的时间烧光。
            if (p == DigitalEmployeeService.Profile.CHIEF) {
                throw new NonRetryable("不能把任务派给总管家自己（禁止自我递归）。"
                        + "能派的只有：" + availableCodes());
            }
            if (goal.isEmpty()) {
                throw new NonRetryable("子任务缺少 goal：派活时必须写清让这位同事做什么，"
                        + "空目标跑起来只会原地打转");
            }
            if (goal.length() > GOAL_MAX_CHARS) {
                goal = goal.substring(0, GOAL_MAX_CHARS);
            }
            String key = agent + "|" + goal;
            if (seen.add(key)) {
                subs.add(new String[]{agent, goal});
            }
        }
        return subs;
    }

    static String availableCodes() {
        StringBuilder sb = new StringBuilder();
        for (DigitalEmployeeService.Profile p : DigitalEmployeeService.Profile.values()) {
            if (p == DigitalEmployeeService.Profile.CHIEF) continue;
            if (sb.length() > 0) sb.append("/");
            sb.append(p.code);
        }
        return sb.toString();
    }

    static String labelOf(String code) {
        DigitalEmployeeService.Profile p = DigitalEmployeeService.Profile.of(code);
        return p == null ? code : p.label;
    }

    // ────────────────────────── 渲染 ──────────────────────────

    private static String renderChild(int idx, ChildResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("· 子任务 ").append(idx).append("：").append(r.agentCode)
          .append("（").append(r.label == null ? r.agentCode : r.label).append("）");
        if (r.taskId != null) sb.append(" #").append(r.taskId);
        sb.append(" —— ").append(r.status);
        sb.append(" · ").append(r.tokens).append(" token · ").append(r.elapsedMs).append("ms");
        sb.append(" · ").append(deliveryText(r));
        sb.append('\n');
        if (r.error != null && !r.error.isEmpty()) {
            sb.append("  失败原因：").append(clip(r.error, 200)).append('\n');
        }
        String ans = r.answer == null ? "" : r.answer.trim();
        if (ans.isEmpty()) {
            // 空结论必须明说是空的，不许让模型把沉默当成默认成功
            sb.append("  结论：本次没有产出任何结论文本").append('\n');
        } else {
            sb.append("  结论：").append(clip(ans.replace("\n", " "), ANSWER_CLIP_CHARS)).append('\n');
        }
        return sb.toString();
    }

    static String deliveryText(ChildResult r) {
        if (r.deliveryTool == null) return "本岗位只出结论，不产出单据";
        if (r.delivered) return "已调用 " + r.deliveryTool + "，产出待审单据";
        return r.deliveryTool + " 本次未被调用，没有产出单据";
    }

    private static String renderSummary(int dispatched, int skipped, List<Map<String, Object>> rows) {
        int ok = 0;
        int bad = 0;
        long tokens = 0;
        long ms = 0;
        int drafts = 0;
        for (Map<String, Object> row : rows) {
            if ("COMPLETED".equals(row.get("status"))) ok++;
            else bad++;
            tokens += ((Number) row.get("tokens")).longValue();
            ms += ((Number) row.get("elapsedMs")).longValue();
            if (Boolean.TRUE.equals(row.get("delivered"))) drafts++;
        }
        StringBuilder sb = new StringBuilder("【派单结果】已派出 ").append(dispatched).append(" 个");
        if (skipped > 0) sb.append("，未派出 ").append(skipped).append(" 个");
        sb.append("：成功 ").append(ok).append(" / 失败 ").append(bad)
          .append(" · 合计 ").append(tokens).append(" token · ").append(ms)
          .append("ms · 其中 ").append(drafts).append(" 个子任务产出了待审单据");
        return sb.append('\n').toString();
    }

    private static Map<String, Object> toLedgerRow(ChildResult r) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("taskId", r.taskId);
        m.put("agentCode", r.agentCode);
        m.put("status", r.status);
        m.put("tokens", r.tokens);
        m.put("elapsedMs", r.elapsedMs);
        m.put("delivered", r.delivered);
        return m;
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
