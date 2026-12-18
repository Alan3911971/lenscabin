package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ProcFactory;
import com.lenscabin.common.entity.ProcFactoryBind;
import com.lenscabin.common.repository.ProcFactoryBindRepository;
import com.lenscabin.common.repository.ProcFactoryRepository;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/**
 * 门店端 App：本店可送单的加工厂。
 *
 * <p>一家门店可能挂多家厂（如旗舰店既送明视、又送另一家），派单时要能选。
 * 这里只返回「绑定了本店且在营业」的厂，默认厂排第一，前端据此预选。</p>
 *
 * <p>单价顺带透出：门店在派单时能看到这家的价，避免送完才发现没谈价。</p>
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppProcFactoryController {

    private final ProcFactoryBindRepository bindRepo;
    private final ProcFactoryRepository factoryRepo;

    public MerchantAppProcFactoryController(ProcFactoryBindRepository bindRepo,
                                            ProcFactoryRepository factoryRepo) {
        this.bindRepo = bindRepo;
        this.factoryRepo = factoryRepo;
    }

    /**
     * GET /merchant/api/app/proc-factories
     * → {success, list:[{id, name, isDefault, unitPrice}]}
     */
    @GetMapping("/proc-factories")
    public Map<String, Object> list() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);

        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "登录已过期，请重新进入");
            return r;
        }

        List<ProcFactoryBind> binds = bindRepo.findByStoreIdAndStatusOrderByIsDefaultDesc(storeId, "ACTIVE");
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProcFactoryBind b : binds) {
            ProcFactory f = factoryRepo.findById(b.getProcFactoryId()).orElse(null);
            if (f == null || !"ACTIVE".equals(f.getStatus())) continue;   // 厂停用了就不出现在选择里
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", f.getId());
            m.put("name", f.getFactoryName());
            m.put("isDefault", b.getIsDefault());
            m.put("unitPrice", b.getUnitPrice());
            out.add(m);
        }

        r.put("success", true);
        r.put("list", out);
        return r;
    }
}
