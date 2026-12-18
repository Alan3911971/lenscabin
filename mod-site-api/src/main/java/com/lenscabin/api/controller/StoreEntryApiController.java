package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 扫码进店入口（2026-11-30）。
 *
 * 店主的专属小程序码 scene = c{门店编号}（如 c866），小程序解析后调这里换出 storeId，
 * 之后的首页装修、首单活动、下单归属都按这家店走。
 * 返回只给顾客端需要的最少信息，不带内部结算 / 合同字段。
 */
@RestController
@RequestMapping("/api/store")
public class StoreEntryApiController {

    private final StoreRepository storeRepo;

    public StoreEntryApiController(StoreRepository storeRepo) {
        this.storeRepo = storeRepo;
    }

    @GetMapping("/by-code")
    public Map<String, Object> byCode(@RequestParam String code) {
        Map<String, Object> r = new HashMap<>();
        String c = code == null ? "" : code.trim();
        // scene 里可能带前缀 c，这里一并容错
        if (c.length() > 1 && (c.charAt(0) == 'c' || c.charAt(0) == 'C')) {
            c = c.substring(1);
        }
        if (!c.matches("\\d{1,10}")) {
            r.put("success", false);
            r.put("message", "工厂店编号不合法");
            return r;
        }

        Optional<Store> opt = storeRepo.findByStoreCode(c);
        if (opt.isEmpty()) {
            r.put("success", false);
            r.put("message", "工厂店不存在");
            return r;
        }
        Store s = opt.get();
        if (s.getStatus() != null && !"ACTIVE".equalsIgnoreCase(s.getStatus())) {
            r.put("success", false);
            r.put("message", "工厂店已停用");
            return r;
        }

        Map<String, Object> d = new HashMap<>();
        d.put("storeId", s.getId());
        d.put("storeCode", s.getStoreCode());
        d.put("storeName", s.getStoreName());
        r.put("success", true);
        r.put("message", "OK");
        r.put("data", d);
        return r;
    }
}
