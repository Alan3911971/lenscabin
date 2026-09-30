package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.repository.StoreConfigRepository;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 试戴参数（性别/年龄段/眼镜类型）C端只读接口。
 * 配置存于 lc_store_config（key=tryon_options，value=JSON），
 * 由门店后台「店铺配置-试戴参数设置」维护；
 * 网站 / 小程序 / App(kiosk) 三端启动时读取，动态渲染试戴参数弹窗。
 * 未配置时返回内置默认选项（与页面默认一致）。
 */
@RestController
@RequestMapping("/api/v1/store")
public class TryonOptionsApiController {

    public static final String KEY_TRYON_OPTIONS = "tryon_options";

    private final StoreConfigRepository configRepo;
    private final ObjectMapper om = new ObjectMapper();

    public TryonOptionsApiController(StoreConfigRepository configRepo) {
        this.configRepo = configRepo;
    }

    @GetMapping("/tryon-options")
    public Map<String, Object> options(@RequestParam(defaultValue = "1") Long storeId) {
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("storeId", storeId);
        resp.put("data", readOptions(storeId));
        return resp;
    }

    private Map<String, Object> readOptions(Long storeId) {
        Optional<StoreConfig> c = configRepo.findByStoreIdAndConfigKey(storeId, KEY_TRYON_OPTIONS);
        if (c.isPresent() && c.get().getConfigValue() != null && !c.get().getConfigValue().isBlank()) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> parsed = om.readValue(c.get().getConfigValue(), Map.class);
                if (parsed != null && !parsed.isEmpty()
                        && parsed.containsKey("gender") && parsed.containsKey("age") && parsed.containsKey("type")) {
                    return parsed;
                }
            } catch (Exception ignored) {
                // 配置损坏则回落默认值
            }
        }
        return defaults();
    }

    /** 内置默认：与页面写死的默认选项一致 */
    public static Map<String, Object> defaults() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gender", opt("male", "男", "female", "女"));
        root.put("age", opt("children", "儿童", "adult", "成人", "elder", "老人"));
        root.put("type", opt("myopia", "近视镜", "sunglasses", "太阳镜", "swimming", "泳镜", "children", "儿童镜"));
        return root;
    }

    private static List<Map<String, String>> opt(String... kv) {
        List<Map<String, String>> list = new ArrayList<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("value", kv[i]);
            m.put("label", kv[i + 1]);
            list.add(m);
        }
        return list;
    }
}
