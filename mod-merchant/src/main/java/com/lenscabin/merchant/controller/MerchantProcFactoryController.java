package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ProcFactory;
import com.lenscabin.common.entity.ProcFactoryBind;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.ProcFactoryBindRepository;
import com.lenscabin.common.repository.ProcFactoryRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.*;

/**
 * 商家后台 — 外发加工厂与门店绑定。
 *
 * <p>没有这个页之前，加工厂和绑定关系只能手工改库。这里做三件事：
 * 建档（含登录账号）、绑定门店（多选 + 默认厂）、启停。</p>
 *
 * <p>删除一律不做：加工厂下挂着历史单，物理删会留下孤儿 {@code proc_factory_id}，
 * 只允许停用（停用后该店登录被拒，但历史单照旧可查）。</p>
 */
@Slf4j
@Controller
@RequestMapping("/merchant/proc-factories")
public class MerchantProcFactoryController {

    private final ProcFactoryRepository factoryRepo;
    private final ProcFactoryBindRepository bindRepo;
    private final StoreRepository storeRepo;
    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public MerchantProcFactoryController(ProcFactoryRepository factoryRepo,
                                         ProcFactoryBindRepository bindRepo,
                                         StoreRepository storeRepo,
                                         JdbcTemplate jdbc) {
        this.factoryRepo = factoryRepo;
        this.bindRepo = bindRepo;
        this.storeRepo = storeRepo;
        this.jdbc = jdbc;
    }

    @GetMapping
    public String list(@RequestParam(required = false) Long edit,
                       @RequestParam(required = false) Long bind,
                       Model model) {
        Long tenantId = MerchantSessionUtils.currentFactoryId();
        /* 2026-12-02 数据隔离：二级店主（866）原来能看到全平台加工厂和别家门店的绑定名。
           单店视角（可见门店只有自己这一家）时：只列本店已绑定的加工厂，绑定门店只显示自己。 */
        Long myStoreId = MerchantSessionUtils.currentStoreId();
        java.util.Set<Long> visible = MerchantOrderController.visibleStoreIds(storeRepo);
        boolean singleStore = myStoreId != null && visible.size() == 1 && visible.contains(myStoreId)
                && !"FACTORY_ADMIN".equals(MerchantSessionUtils.currentRole());

        List<ProcFactory> factories = factoryRepo.findAll();
        factories.sort(Comparator.comparing(ProcFactory::getId));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (ProcFactory f : factories) {
            List<ProcFactoryBind> bs = bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(f.getId(), "ACTIVE");
            if (singleStore) {
                bs = bs.stream().filter(b -> myStoreId.equals(b.getStoreId()))
                        .collect(java.util.stream.Collectors.toList());
                if (bs.isEmpty()) continue;   // 本店没绑这家厂，就不该出现在店主视野里
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("f", f);
            m.put("bindCount", bs.size());
            List<String> names = new ArrayList<>();
            for (ProcFactoryBind b : bs) names.add(b.getStoreName() == null ? ("门店#" + b.getStoreId()) : b.getStoreName());
            m.put("bindNames", String.join("、", names));
            rows.add(m);
        }

        model.addAttribute("rows", rows);
        model.addAttribute("editFactory", edit == null ? null : factoryRepo.findById(edit).orElse(null));

        if (bind != null) {
            model.addAttribute("bindFactory", factoryRepo.findById(bind).orElse(null));
            List<Store> stores = singleStore
                    ? storeRepo.findAllById(java.util.Collections.singletonList(myStoreId))
                    : storeRepo.findByFactoryIdOrderByStoreNameAsc(tenantId);
            List<ProcFactoryBind> cur = bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(bind, "ACTIVE");
            Set<Long> checked = new HashSet<>();
            Long def = null;
            for (ProcFactoryBind b : cur) {
                checked.add(b.getStoreId());
                if (b.getIsDefault() != null && b.getIsDefault() == 1) def = b.getStoreId();
            }
            model.addAttribute("stores", stores);
            model.addAttribute("checked", checked);
            model.addAttribute("defaultStoreId", def);
        }

        model.addAttribute("pageTitle", "加工厂与绑定");
        // 指标卡（2026-12-17 列表页标准块）：口径为当前商家可见的全量加工厂，不受页面筛选影响
        long activeFactories = 0;
        int boundStores = 0;
        for (Map<String, Object> row : rows) {
            Object fObj = row.get("f");
            if (fObj instanceof ProcFactory && "ACTIVE".equals(((ProcFactory) fObj).getStatus())) {
                activeFactories++;
            }
            Object bindCount = row.get("bindCount");
            if (bindCount instanceof Number) {
                boundStores += ((Number) bindCount).intValue();
            }
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("加工厂总数", rows.size()),
                ListStats.stat("启用中", activeFactories, "ok"),
                ListStats.stat("已停用", rows.size() - activeFactories, "warn"),
                ListStats.stat("已绑定门店", boundStores, "accent")
        ));
        return "proc-factories";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String factoryName,
                       @RequestParam(required = false) String factoryNo,
                       @RequestParam(required = false) String contactPerson,
                       @RequestParam(required = false) String phone,
                       @RequestParam(required = false) String address,
                       @RequestParam String loginAccount,
                       @RequestParam(required = false) String loginPwd,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {

        String name = factoryName == null ? "" : factoryName.trim();
        String acc = loginAccount == null ? "" : loginAccount.trim();
        if (name.isEmpty() || acc.isEmpty()) {
            ra.addFlashAttribute("error", "厂名和登录账号不能空");
            return "redirect:/merchant/proc-factories";
        }

        // 账号唯一（不同厂不能共用一个登录名）
        ProcFactory sameAcc = factoryRepo.findByLoginAccount(acc).orElse(null);
        if (sameAcc != null && !sameAcc.getId().equals(id)) {
            ra.addFlashAttribute("error", "登录账号「" + acc + "」已被 " + sameAcc.getFactoryName() + " 占用");
            return "redirect:/merchant/proc-factories";
        }

        ProcFactory f;
        boolean isNew = (id == null);
        if (isNew) {
            f = new ProcFactory();
            if (loginPwd == null || loginPwd.trim().isEmpty()) {
                ra.addFlashAttribute("error", "新建加工厂必须设一个登录密码");
                return "redirect:/merchant/proc-factories";
            }
        } else {
            f = factoryRepo.findById(id).orElse(null);
            if (f == null) {
                ra.addFlashAttribute("error", "加工厂不存在");
                return "redirect:/merchant/proc-factories";
            }
        }

        f.setFactoryName(name);
        f.setLoginAccount(acc);
        f.setContactPerson(emptyToNull(contactPerson));
        f.setPhone(emptyToNull(phone));
        f.setAddress(emptyToNull(address));
        f.setRemark(emptyToNull(remark));
        f.setStatus(status == null || status.trim().isEmpty() ? "ACTIVE" : status.trim());

        if (factoryNo != null && !factoryNo.trim().isEmpty()) {
            f.setFactoryNo(factoryNo.trim());
        } else if (isNew) {
            f.setFactoryNo("JG" + String.format("%03d", factoryRepo.count() + 1));
        }

        // 密码留空 = 不改（编辑时不至于把人家密码清掉）
        if (loginPwd != null && !loginPwd.trim().isEmpty()) {
            f.setLoginPwd(encoder.encode(loginPwd.trim()));
        }

        factoryRepo.save(f);
        log.info("[加工厂] 保存 id={} name={} by factoryId={}", f.getId(), f.getFactoryName(),
                MerchantSessionUtils.currentFactoryId());
        ra.addFlashAttribute("success", isNew ? "加工厂已建档" : "加工厂已更新");
        return "redirect:/merchant/proc-factories";
    }

    @PostMapping("/{id}/bind")
    public String bind(@PathVariable Long id,
                       @RequestParam(required = false) List<Long> storeIds,
                       @RequestParam(required = false) Long defaultStoreId,
                       RedirectAttributes ra) {
        Long tenantId = MerchantSessionUtils.currentFactoryId();
        ProcFactory f = factoryRepo.findById(id).orElse(null);
        if (f == null) {
            ra.addFlashAttribute("error", "加工厂不存在");
            return "redirect:/merchant/proc-factories";
        }

        Map<Long, String> mine = new LinkedHashMap<>();
        for (Store s : storeRepo.findByFactoryIdOrderByStoreNameAsc(tenantId)) {
            mine.put(s.getId(), s.getStoreName());
        }

        // 只重刷本商家自己的绑定，别家商家的绑定不动
        jdbc.update("delete from lc_proc_factory_bind where proc_factory_id = ? and tenant_id = ?", id, tenantId);

        int n = 0;
        if (storeIds != null) {
            for (Long sid : storeIds) {
                if (!mine.containsKey(sid)) continue;   // 越权门店直接跳过
                int def = (defaultStoreId != null && defaultStoreId.equals(sid)) ? 1 : 0;
                jdbc.update("insert into lc_proc_factory_bind "
                                + "(proc_factory_id, tenant_id, store_id, store_name, is_default, status, created_at) "
                                + "values (?,?,?,?,?,'ACTIVE',now())",
                        id, tenantId, sid, mine.get(sid), def);
                n++;
            }
        }
        log.info("[加工厂] 绑定 factoryId={} -> {} 家门店，默认={}", id, n, defaultStoreId);
        ra.addFlashAttribute("success", "已绑定 " + n + " 家门店");
        return "redirect:/merchant/proc-factories";
    }

    @PostMapping("/{id}/toggle")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        ProcFactory f = factoryRepo.findById(id).orElse(null);
        if (f == null) {
            ra.addFlashAttribute("error", "加工厂不存在");
            return "redirect:/merchant/proc-factories";
        }
        f.setStatus("ACTIVE".equals(f.getStatus()) ? "DISABLED" : "ACTIVE");
        factoryRepo.save(f);
        ra.addFlashAttribute("success", "已" + ("ACTIVE".equals(f.getStatus()) ? "启用" : "停用"));
        return "redirect:/merchant/proc-factories";
    }

    private static String emptyToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
