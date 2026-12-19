package com.lenscabin.api.controller;

import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.repository.StoreConfigRepository;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * C端功能开关（Feature Flag）只读接口。
 * 小程序启动时拉取，决定 AI 试戴等功能入口是否显示。
 * 开关存于 lc_store_config（key=feature_xxx），由门店后台控制。
 * 缺省（未配置）一律按"关闭"处理，便于先提审、通过后再后台打开。
 */
@RestController
@RequestMapping("/api/v1/store")
public class FeatureFlagApiController {

    public static final String KEY_AI_TRYON = "feature_ai_tryon";
    public static final String KEY_CUSTOMER_MULTIMEDIA = "feature_customer_multimedia";

    private final StoreConfigRepository configRepo;

    public FeatureFlagApiController(StoreConfigRepository configRepo) {
        this.configRepo = configRepo;
    }

    @GetMapping("/feature-flags")
    public Map<String, Object> flags(@RequestParam(defaultValue = "1") Long storeId) {
        Map<String, Object> flags = new HashMap<>();
        flags.put("aiTryon", readBool(storeId, KEY_AI_TRYON, false));
        flags.put("customerMultimedia", readBool(storeId, KEY_CUSTOMER_MULTIMEDIA, false));

        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("storeId", storeId);
        resp.put("flags", flags);
        return resp;
    }

    private boolean readBool(Long storeId, String key, boolean def) {
        Optional<StoreConfig> c = configRepo.findByStoreIdAndConfigKey(storeId, key);
        if (c.isEmpty() || c.get().getConfigValue() == null) {
            return def;
        }
        String v = c.get().getConfigValue().trim().toLowerCase();
        return v.equals("true") || v.equals("1") || v.equals("on") || v.equals("yes");
    }
}
