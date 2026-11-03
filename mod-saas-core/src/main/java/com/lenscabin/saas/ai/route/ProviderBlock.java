package com.lenscabin.saas.ai.route;

/**
 * P1 · 三线 × 供应商块身份与独立钱包域（用户硬口径②三线分离、④欠费不替付、⑦智云内梯队、⑧火山三线独立块）。
 *
 * <p>本类只固化<b>块身份与钱包归属事实</b>，纯常量、无副作用、不做路由开关判断：
 * 跨块是否允许切换由 {@link TryonRouteGovernor} 与未来协调层结合 D3/D5 决策决定；
 * 本类不规定路由策略，仅保证“谁执行、费用记谁钱包、不替主块垫付”这一记账归属可被单独查询。</p>
 *
 * <p>钱包域（{@link #walletDomain}）约定：</p>
 * <ul>
 *   <li>智云试戴 {@code zy_tryon} 与火山试戴 {@code volc_tryon} 为两个独立钱包域（②智云/火山独立钱包）；</li>
 *   <li>火山试戴 / 文本 / 视频各自独立块、独立钱包域（⑧火山三线独立设置块，不混用 key 与账）；</li>
 *   <li>文本 OmniRoute {@code text_omni} 为独立文本线钱包域；</li>
 *   <li>欠费（QUOTA_EXHAUSTED）禁止切换、只提示充值的行为由 Governor 保证，不在此判定。</li>
 * </ul>
 */
public enum ProviderBlock {

    /** 智云 · 试戴（默认主位；内部允许跨模型候选梯队升降级，仍属同一钱包域）。 */
    ZY_TRYON("zy_tryon", Line.TRYON, "智云·试戴"),
    /** 火山 · 试戴（CV / Ark 同属火山试戴钱包域；与智云独立）。 */
    VOLC_TRYON("volc_tryon", Line.TRYON, "火山·试戴"),
    /** 火山 · 文本（预留块；本期文本主走 OmniRoute，不点亮）。 */
    VOLC_TEXT("volc_text", Line.TEXT, "火山·文本(预留)"),
    /** 火山 · 视频（D13 备块门禁默认关闭，钱包域与试戴/文本分开）。 */
    VOLC_VIDEO("volc_video", Line.VIDEO, "火山·视频(预留)"),
    /** 文本 · OmniRoute 网关（文本线主块；组合名白名单见 D7）。 */
    TEXT_OMNI("text_omni", Line.TEXT, "文本·OmniRoute网关");

    /** 业务线：试戴 / 文本 / 视频（三线分离硬口径①）。 */
    public enum Line {
        TRYON, TEXT, VIDEO
    }

    private final String walletDomain;
    private final Line line;
    private final String label;

    ProviderBlock(String walletDomain, Line line, String label) {
        this.walletDomain = walletDomain;
        this.line = line;
        this.label = label;
    }

    /** 记账钱包域：请求由哪块执行，费用归属该域；禁止跨域垫付。 */
    public String walletDomain() {
        return walletDomain;
    }

    public Line line() {
        return line;
    }

    public String label() {
        return label;
    }

    /** 是否同一钱包域（费用可归并记账；null 视为不同，保守不合并）。 */
    public static boolean sharesWallet(ProviderBlock a, ProviderBlock b) {
        return a != null && b != null && a.walletDomain.equals(b.walletDomain);
    }

    /** 是否同一业务线（试戴/文本/视频）；同线不代表同钱包，需再查 {@link #sharesWallet}。 */
    public static boolean sameLine(ProviderBlock a, ProviderBlock b) {
        return a != null && b != null && a.line == b.line;
    }

    /**
     * 按块标识（即 {@link #walletDomain()}）精确查表；刻意不忽略大小写、不 trim、不做前缀/包含模糊匹配
     * （硬口径：无模糊兜底）。
     *
     * @return 登记在册的块；入参为 null、空白或未登记标识时返回 {@code null}，交由协调层判 {@code EMPTY_PRIMARY}，
     *         禁止静默落到任何默认块或危险回落。
     */
    public static ProviderBlock fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (ProviderBlock b : values()) {
            if (b.walletDomain.equals(code)) {
                return b;
            }
        }
        return null;
    }
}
