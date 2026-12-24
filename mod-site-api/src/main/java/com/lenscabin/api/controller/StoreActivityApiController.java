package com.lenscabin.api.controller;

import com.lenscabin.api.service.StoreActivityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * C端活动接口：返回门店当前对顾客开放的秒杀 / 拼团活动。
 *
 * <p><b>为什么需要它</b>：后台「营销活动」分组里可以建秒杀、拼团，数据真实落在
 * {@code lc_flash_sale} / {@code lc_group_buy}；但此前<b>没有任何顾客端接口读取它们</b>，
 * 导致 PC 官网首页与小程序首页都看不到活动（首页接口只返回轮播图、品牌墙与模块开关）。
 * 本接口补上「后台配置 → 顾客首页」这条链路，PC 与小程序共用同一份口径。</p>
 *
 * <p>组装逻辑见 {@link StoreActivityService}，小程序首页接口也复用同一份数据。</p>
 */
@RestController
@RequestMapping("/api/v1/store")
public class StoreActivityApiController {

    private final StoreActivityService activityService;

    public StoreActivityApiController(StoreActivityService activityService) {
        this.activityService = activityService;
    }

    @GetMapping("/activities")
    public Map<String, Object> activities(@RequestParam(defaultValue = "1") Long storeId) {
        List<Map<String, Object>> flash = activityService.flashSales(storeId);
        List<Map<String, Object>> group = activityService.groupBuys(storeId);
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("flashSales", flash);
        resp.put("groupBuys", group);
        resp.put("total", flash.size() + group.size());
        resp.put("serverTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return resp;
    }
}
