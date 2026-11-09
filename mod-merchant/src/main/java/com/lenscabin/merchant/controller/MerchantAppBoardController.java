package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App 经营分析（只读）—— 2026-11-09 新建（第 2 批第 8 屏 s-bizana）。
 *
 * <p><b>为什么这里只有几行委托代码，没有第二套 SQL</b>：
 * 经营分析在 PC 端已经有唯一取数口 {@code GET /merchant/api/board/stats}
 * （{@link MerchantBoardStatsController}，10 页 80 KPI 60 面板同源）。
 * App 若另写一份聚合，同一个「今日营收」会出现两个数——本项目反复踩过口径分裂的坑。
 * 所以本类只做三件事：把 token 里的门店/角色翻译成大屏需要的参数、调同一个方法、把
 * 会话版不需要的敏感/无关字段整理一下。
 *
 * <p><b>鉴权</b>：整类限 {@code MANAGER}（店长及以上）。理由是这套数据是门店经营全貌
 * （营收 / 客单价 / 退款率 / 导购业绩），属金额类口径，与 {@code /finance/*} 同级。
 *
 * <p><b>不造数</b>：{@code statsFor} 里没有数据来源的面板本来就不输出，前端按「有几个块
 * 渲染几个块」处理，缺失一律显示「—」并在页脚说明，绝不补 0。
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppBoardController {

    private final MerchantBoardStatsController boardStats;
    private final JdbcTemplate jdbc;

    public MerchantAppBoardController(MerchantBoardStatsController boardStats, JdbcTemplate jdbc) {
        this.boardStats = boardStats;
        this.jdbc = jdbc;
    }

    /**
     * 经营分析（只读）
     * GET /merchant/api/app/board/stats
     *
     * <p>门店维度取 token 里的 storeId（不接受前端传 storeId：App 是单店视角，
     * 允许传参就等于给了一个越权看别家店的入口）。{@code factoryId} 由门店反查
     * {@code lc_store.factory_id}，查不到时按 -1 处理 —— 返回空数据比报错好，
     * 报错会让店长以为整个 App 坏了。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/board/stats")
    public Map<String, Object> stats() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }
        String role = MerchantAppContext.currentRole();

        Long factoryId = null;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT factory_id FROM lc_store WHERE id = ?", storeId);
        if (!rows.isEmpty() && rows.get(0).get("factory_id") != null) {
            factoryId = ((Number) rows.get(0).get("factory_id")).longValue();
        }
        if (factoryId == null) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("success", false);
            empty.put("error", "门店未绑定厂商主体，无法汇总经营数据（请到电脑端检查门店归属）");
            return empty;
        }

        // FACTORY_ADMIN 在 App 里没有「全厂汇总」这个场景：门店账号看自己店，
        // 传 sessionStoreId 作为天花板，storeIdParam 传 null。
        Map<String, Object> r = boardStats.statsFor(factoryId, role, storeId, null);
        r.put("appStoreId", storeId);
        r.put("appRole", role);
        return r;
    }
}
