package com.lenscabin.admin.config;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SaaS 系统配置「受控 upsert」决策策略（P2.1，纯静态、无 Spring 注解、无状态、可离线单测）。
 *
 * <p>双闸门语义（见 docs/AI主备治理_P2受控upsert白名单双闸门草案_v1.md §3）：
 * <ul>
 *   <li>G1 {@link Decision#UPDATE_EXISTING}：库中已存在的行一律允许更新，不做白名单拦截，
 *       保证跨模块既有键（huoshan.*、ai.brand.*、ai.schedule.*、geo.provider.*、quota.* 等）零回归。</li>
 *   <li>G2 {@link Decision#INSERT_NEW}：库中不存在、且精确命中 {@link #ALLOWED_NEW_KEYS} 的键才允许首次 insert。</li>
 *   <li>{@link Decision#REJECT_UNLISTED}：库中不存在且未登记的键不 insert、不抛错，由调用方记 warn（仅记 key，不记 value）。</li>
 * </ul>
 *
 * <p>安全约束：
 * <ul>
 *   <li>白名单为「精确键集合」，禁止前缀通配（不得用 startsWith("ai.") 之类整体放行）。</li>
 *   <li>已登记：B1 文本主块七键（{@code ai.omniroute.*}，含视觉通道三键）+ B3 试戴主备九键
 *       （{@code volc.tryon.ark.enabled} 与 {@code tryon.standby.*}）。B3 自 P1.2-S-b/S-c 接线后
 *       由 {@code TryonRouteService} 每次调用实时读取，缺省值即 D17 保守初值（{@code enabled=false}），
 *       因此「建档空行」不改变线上行为；页面渲染时以「未初始化」标识区分「未建档」与「已建档但留空」。</li>
 *   <li>B2 智云候选梯队、B4 火山文本独立块、B5 视频参数、B6 视频备块，以及自动 failback / 欠费替付 / 视频扣费开关，
 *       在对应决策（S2、P3 实测、D7/D9、D11、D13、D4/D5/D10）拍板前一律不登记；新增键必须先改本类并补单测。</li>
 *   <li>本类不持有、不生成任何密钥值；insert 时只写 description，value 由表单传入且可为空。</li>
 * </ul>
 */
public final class ConfigUpsertPolicy {

    private ConfigUpsertPolicy() {
    }

    /** 保存动作决策结果。 */
    public enum Decision {
        /** G1：行已存在，更新 value（不拦截）。 */
        UPDATE_EXISTING,
        /** G2：行不存在且精确命中白名单，允许 insert。 */
        INSERT_NEW,
        /** 行不存在且未登记：拒绝新建，不抛错。 */
        REJECT_UNLISTED
    }

    /**
     * 允许「首次新建」的精确键白名单：key -> 后台说明（description，不含任何密钥值）。
     * 初始仅 B1 文本主块（ai.omniroute.*）四键；LinkedHashMap 保持登记顺序便于排查。
     */
    private static final Map<String, String> ALLOWED_NEW_KEYS = new LinkedHashMap<>();

    static {
        ALLOWED_NEW_KEYS.put("ai.omniroute.api_url", "文本对话网关地址(OmniRoute)");
        ALLOWED_NEW_KEYS.put("ai.omniroute.model", "文本对话模型/组合名(组合名强校验待 D7)");
        ALLOWED_NEW_KEYS.put("ai.omniroute.api_key", "文本对话网关密钥");
        ALLOWED_NEW_KEYS.put("ai.omniroute.timeout", "文本对话超时秒数");

        // 视觉通道（多模态看图）：与文本主块隔离，留空回落文本通道。
        // 调用计费遵循既有商家模型额度（StoreQuotaModel 原子扣费 + QuotaConsumption 流水，见 ModelRouterService.chatCompletionWithImages），
        // 本白名单只负责「允许后台首次建档」，不引入任何计费/免费开关。
        ALLOWED_NEW_KEYS.put("ai.omniroute.vision.api_url", "视觉通道网关地址(多模态看图，留空回落文本通道)");
        ALLOWED_NEW_KEYS.put("ai.omniroute.vision.model", "视觉通道模型(多模态看图，如 doubao-seed-2-1-turbo / qwen3-vl-plus)");
        ALLOWED_NEW_KEYS.put("ai.omniroute.vision.api_key", "视觉通道网关密钥(多模态看图)");

        // B3 试戴主备块（P1.2-S-b/S-c 接线后由 TryonRouteService 实时读取；缺省值即 D17 保守初值）
        ALLOWED_NEW_KEYS.put("volc.tryon.ark.enabled", "试戴备块(火山ARK)启用门禁，默认 false");
        ALLOWED_NEW_KEYS.put("tryon.standby.enabled", "试戴主备治理总开关，默认 false=恒走主");
        ALLOWED_NEW_KEYS.put("tryon.standby.block", "试戴备块标识(当前固定 volc.tryon.ark)");
        ALLOWED_NEW_KEYS.put("tryon.standby.forcePrimary", "试戴可用性故障人工锁主(对欠费不生效)");
        ALLOWED_NEW_KEYS.put("tryon.standby.faildownThreshold", "试戴连续可降级失败达此数转备(初值2)");
        ALLOWED_NEW_KEYS.put("tryon.standby.minStandbySeconds", "试戴回主冷却秒数(初值180，不约束切备)");
        ALLOWED_NEW_KEYS.put("tryon.standby.authFailDegrade", "试戴401/403是否计入降级(初值false)");
        ALLOWED_NEW_KEYS.put("tryon.standby.probeSuccessStreak", "试戴自动回切所需连续主成功数(初值3)");
        ALLOWED_NEW_KEYS.put("tryon.standby.autoFailbackEnabled", "试戴自动回切开关(初值false，手动回主为主)");
    }

    /**
     * 决策保存动作。
     *
     * @param key    配置键（已去掉 config_ 前缀）；null/空白按未登记处理，不抛异常
     * @param exists 库中是否已存在该行
     */
    public static Decision decide(String key, boolean exists) {
        if (exists) {
            return Decision.UPDATE_EXISTING;
        }
        if (allowsNew(key)) {
            return Decision.INSERT_NEW;
        }
        return Decision.REJECT_UNLISTED;
    }

    /** 精确键是否允许新建（G2）。空白/null 返回 false。 */
    public static boolean allowsNew(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        return ALLOWED_NEW_KEYS.containsKey(key);
    }

    /** 取白名单登记的后台说明；未登记返回 null（调用方不得据此 insert）。 */
    public static String descriptionOf(String key) {
        if (key == null) {
            return null;
        }
        return ALLOWED_NEW_KEYS.get(key);
    }

    /** 调试/日志用：当前允许新建的精确键数量（不含 G1 既有键）。 */
    public static int allowedNewKeyCount() {
        return ALLOWED_NEW_KEYS.size();
    }

    /**
     * 只读键视图（保持登记顺序）：供配置页把「白名单已登记但库中尚无行」的键渲染成
     * 「未初始化」草稿行，保存时走 G2 首次建档。
     *
     * <p>返回不可变集合，调用方无法增删；本方法不返回也不生成任何值。</p>
     */
    public static java.util.Set<String> allowedNewKeys() {
        return java.util.Collections.unmodifiableSet(ALLOWED_NEW_KEYS.keySet());
    }
}
