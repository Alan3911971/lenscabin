package com.lenscabin.saas.ai.route;

import java.util.Objects;

/**
 * P1 · 单个候选模型（对应 §3.2 {@code tryon.candidates.json} 一行：order/provider/code/keyRef/enabled/verified）。
 *
 * <p>纯不可变规则对象，不发起网络调用、不保存密钥明文；密钥仅以 {@code keyRef} 引用 secret 型配置键。
 * 点亮门槛（§4.3）：仅 {@code enabled && verified} 才是可用候选；未实测（verified=false）保持关闭，
 * 即使人工 enabled 也不得被梯队选中（{@link #isUsable()}）。</p>
 *
 * @param order     同 provider 内的优先级序号，从 1 起、唯一（由 {@link CandidateLadder} 校验唯一递增）
 * @param provider  归属供应商标识，如 {@code "zhiyun"} / {@code "volc"}；跨 provider 不允许混入同一梯队
 * @param modelCode 供应商真实模型 code（须外部实测确认，禁止臆造）
 * @param keyRef    secret 配置键引用，密钥值永不出现在本对象内
 * @param enabled   运营是否启用
 * @param verified  是否通过外部实测闭环（提交/出图/错误码/计费），P3 前默认 false
 */
public record CandidateModel(int order, String provider, String modelCode,
                             String keyRef, boolean enabled, boolean verified) {

    public CandidateModel {
        if (order < 1) {
            throw new IllegalArgumentException("候选 order 必须 >= 1");
        }
        Objects.requireNonNull(modelCode, "modelCode 不能为空");
    }

    /** 是否可被梯队选中：必须同时满足启用与实测通过。 */
    public boolean isUsable() {
        return enabled && verified;
    }

    /** 安全构造入口，字段校验由紧凑构造器统一负责。 */
    public static CandidateModel of(int order, String provider, String modelCode,
                                    String keyRef, boolean enabled, boolean verified) {
        return new CandidateModel(order, provider, modelCode, keyRef, enabled, verified);
    }
}
