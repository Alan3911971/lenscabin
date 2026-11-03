package com.lenscabin.saas.ai.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * P1 · 同一 provider（同一钱包域）内的有序候选梯队。
 *
 * <p>落实硬口径⑦：<b>仅智云内部允许跨模型候选梯队升降级</b>；跨 provider（智云 ↔ 火山）不构造同一梯队，
 * 避免模糊兜底与跨钱包混用。纯规则、不可变、不发网络、不发起调用；当前作为配置模型地基，
 * 候选真实点亮（verified=true）在 P3 外部实测完成后进行。</p>
 *
 * <p>可用规则：按 {@link CandidateModel#order()} 升序，返回首个 {@link CandidateModel#isUsable()}
 * （enabled && verified）的候选；无可用候选返回空，调用方（未来协调层）按显式空态处理，不得回退模拟成功。</p>
 */
public final class CandidateLadder {

    private final String provider;
    private final List<CandidateModel> candidates;

    private CandidateLadder(String provider, List<CandidateModel> ordered) {
        this.provider = provider;
        this.candidates = Collections.unmodifiableList(new ArrayList<>(ordered));
    }

    /**
     * 构造某 provider 的有序梯队；拒绝跨 provider 混入与重复 order。
     *
     * @throws IllegalArgumentException provider 为空、候选混入其他 provider 或 order 重复
     */
    public static CandidateLadder forProvider(String provider, List<CandidateModel> input) {
        if (provider == null || provider.isBlank()) {
            throw new IllegalArgumentException("梯队 provider 不能为空");
        }
        List<CandidateModel> list = new ArrayList<>(input == null ? List.of() : input);
        Set<Integer> usedOrders = new LinkedHashSet<>();
        for (CandidateModel c : list) {
            if (!provider.equals(c.provider())) {
                throw new IllegalArgumentException("梯队仅允许同一 provider [" + provider + "]，混入: " + c.provider());
            }
            if (!usedOrders.add(c.order())) {
                throw new IllegalArgumentException("梯队内 order 重复: " + c.order());
            }
        }
        list.sort((x, y) -> Integer.compare(x.order(), y.order()));
        return new CandidateLadder(provider, list);
    }

    public String provider() {
        return provider;
    }

    /** 按 order 升序的不可变候选副本。 */
    public List<CandidateModel> ordered() {
        return candidates;
    }

    /** 首个可用候选（enabled && verified）；无则 {@link Optional#empty()}。 */
    public Optional<CandidateModel> firstUsable() {
        return candidates.stream().filter(CandidateModel::isUsable).findFirst();
    }

    public boolean anyUsable() {
        return firstUsable().isPresent();
    }

    /** 1 起始名次；未找到返回 -1。 */
    public int rankOf(String modelCode) {
        if (modelCode == null) {
            return -1;
        }
        for (int i = 0; i < candidates.size(); i++) {
            if (modelCode.equals(candidates.get(i).modelCode())) {
                return i + 1;
            }
        }
        return -1;
    }
}
