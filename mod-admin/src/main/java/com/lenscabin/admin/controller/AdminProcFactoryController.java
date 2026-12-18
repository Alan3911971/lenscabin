package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Factory;
import com.lenscabin.common.entity.ProcFactory;
import com.lenscabin.common.entity.ProcFactoryBind;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.FactoryRepository;
import com.lenscabin.common.repository.ProcFactoryBindRepository;
import com.lenscabin.common.repository.ProcFactoryRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.*;

/**
 * SaaS 后台 — 外发加工厂管理。
 *
 * <p>加工厂是平台级资源：一家厂同时服务多个商家的多家门店，所以维护入口放在总部后台，
 * 不放各商家自己的后台。绑定关系仍然一行一个「加工厂 × 门店」，带上 tenant_id 与 store_id，
 * 各商家看到的就是自己那几行。</p>
 *
 * <p>不提供删除，只有停用：厂下挂着历史订单，物理删会留下孤儿 {@code proc_factory_id}。</p>
 */
@Slf4j
@Controller
@RequestMapping("/admin/proc-factories")
public class AdminProcFactoryController {

    private final ProcFactoryRepository procFactoryRepo;
    private final ProcFactoryBindRepository bindRepo;
    private final FactoryRepository tenantRepo;
    private final StoreRepository storeRepo;
    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AdminProcFactoryController(ProcFactoryRepository procFactoryRepo,
                                      ProcFactoryBindRepository bindRepo,
                                      FactoryRepository tenantRepo,
                                      StoreRepository storeRepo,
                                      JdbcTemplate jdbc) {
        this.procFactoryRepo = procFactoryRepo;
        this.bindRepo = bindRepo;
        this.tenantRepo = tenantRepo;
        this.storeRepo = storeRepo;
        this.jdbc = jdbc;
    }

    @GetMapping
    public String list(@RequestParam(required = false) Long edit,
                       @RequestParam(required = false) Long bind,
                       Model model) {
        List<ProcFactory> all = procFactoryRepo.findAll();
        all.sort(Comparator.comparing(ProcFactory::getId));

        List<Map<String, Object>> rows = new ArrayList<>();
        int activeCount = 0;
        int boundStoreTotal = 0;
        for (ProcFactory f : all) {
            if ("ACTIVE".equals(f.getStatus())) activeCount++;
            List<ProcFactoryBind> bs = bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(f.getId(), "ACTIVE");
            boundStoreTotal += bs.size();
            List<String> names = new ArrayList<>();
            for (ProcFactoryBind b : bs) {
                names.add(b.getStoreName() == null ? ("门店#" + b.getStoreId()) : b.getStoreName());
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("f", f);
            m.put("bindCount", bs.size());
            m.put("bindNames", names.isEmpty() ? "—" : String.join("、", names));
            rows.add(m);
        }

        model.addAttribute("rows", rows);
        model.addAttribute("total", all.size());
        model.addAttribute("activeCount", activeCount);
        model.addAttribute("boundStoreTotal", boundStoreTotal);
        // 指标卡口径：全量加工厂真实聚合（供顶部标准指标卡）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("加工厂总数", all.size(), "accent"),
                ListStats.stat("启用中", activeCount, "ok"),
                ListStats.stat("已接活门店（去重）", boundStoreTotal)
        ));
        model.addAttribute("editFactory", edit == null ? null : procFactoryRepo.findById(edit).orElse(null));

        if (bind != null) {
            ProcFactory bf = procFactoryRepo.findById(bind).orElse(null);
            model.addAttribute("bindFactory", bf);
            if (bf != null) {
                // 按商家分组列出所有门店，勾选状态从绑定表来
                List<Factory> tenants = tenantRepo.findAll();
                tenants.sort(Comparator.comparing(Factory::getId));

                List<ProcFactoryBind> cur = bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(bind, "ACTIVE");
                Set<Long> checked = new HashSet<>();
                Set<Long> defaults = new HashSet<>();
                // 2026-12-01：加工厂自己给各门店报的价（元/副），总部这边只读展示
                Map<Long, java.math.BigDecimal> prices = new HashMap<>();
                Map<Long, String> priceNotes = new HashMap<>();
                for (ProcFactoryBind b : cur) {
                    checked.add(b.getStoreId());
                    if (b.getIsDefault() != null && b.getIsDefault() == 1) defaults.add(b.getStoreId());
                    if (b.getUnitPrice() != null) prices.put(b.getStoreId(), b.getUnitPrice());
                    if (b.getPriceNote() != null) priceNotes.put(b.getStoreId(), b.getPriceNote());
                }

                List<Map<String, Object>> groups = new ArrayList<>();
                for (Factory t : tenants) {
                    List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(t.getId());
                    if (stores.isEmpty()) continue;
                    List<Map<String, Object>> items = new ArrayList<>();
                    for (Store s : stores) {
                        Map<String, Object> it = new LinkedHashMap<>();
                        it.put("id", s.getId());
                        it.put("name", s.getStoreName());
                        it.put("status", s.getStatus());
                        it.put("checked", checked.contains(s.getId()));
                        it.put("isDefault", defaults.contains(s.getId()));
                        it.put("unitPrice", prices.get(s.getId()));
                        it.put("priceNote", priceNotes.get(s.getId()));
                        items.add(it);
                    }
                    Map<String, Object> g = new LinkedHashMap<>();
                    g.put("tenantName", t.getFactoryName());
                    g.put("stores", items);
                    groups.add(g);
                }
                model.addAttribute("groups", groups);
            }
        }

        model.addAttribute("pageTitle", "加工厂管理");
        return "admin/proc-factories";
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
            return "redirect:/admin/proc-factories";
        }

        ProcFactory sameAcc = procFactoryRepo.findByLoginAccount(acc).orElse(null);
        if (sameAcc != null && !sameAcc.getId().equals(id)) {
            ra.addFlashAttribute("error", "登录账号「" + acc + "」已被 " + sameAcc.getFactoryName() + " 占用");
            return "redirect:/admin/proc-factories";
        }

        boolean isNew = (id == null);
        ProcFactory f;
        if (isNew) {
            if (loginPwd == null || loginPwd.trim().isEmpty()) {
                ra.addFlashAttribute("error", "新建加工厂必须设一个登录密码");
                return "redirect:/admin/proc-factories";
            }
            f = new ProcFactory();
        } else {
            f = procFactoryRepo.findById(id).orElse(null);
            if (f == null) {
                ra.addFlashAttribute("error", "加工厂不存在");
                return "redirect:/admin/proc-factories";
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
            f.setFactoryNo("JG" + String.format("%03d", procFactoryRepo.count() + 1));
        }
        if (loginPwd != null && !loginPwd.trim().isEmpty()) {
            f.setLoginPwd(encoder.encode(loginPwd.trim()));
        }

        procFactoryRepo.save(f);
        log.info("[SaaS加工厂] 保存 id={} name={} account={}", f.getId(), f.getFactoryName(), acc);
        ra.addFlashAttribute("success", isNew ? "加工厂已建档" : "加工厂已更新");
        return "redirect:/admin/proc-factories";
    }

    @PostMapping("/{id}/bind")
    public String bind(@PathVariable Long id,
                       @RequestParam(required = false) List<Long> storeIds,
                       @RequestParam(required = false) List<Long> defaultStoreIds,
                       RedirectAttributes ra) {
        ProcFactory f = procFactoryRepo.findById(id).orElse(null);
        if (f == null) {
            ra.addFlashAttribute("error", "加工厂不存在");
            return "redirect:/admin/proc-factories";
        }

        Set<Long> want = new HashSet<>(storeIds == null ? Collections.emptyList() : storeIds);
        Set<Long> wantDefault = new HashSet<>(defaultStoreIds == null ? Collections.emptyList() : defaultStoreIds);
        wantDefault.retainAll(want);   // 没勾接活的不能当默认

        // 门店 → (商家 id, 名称)：只接受库里真实存在的门店
        Map<Long, Store> storeMap = new LinkedHashMap<>();
        for (Store s : storeRepo.findAll()) storeMap.put(s.getId(), s);

        jdbc.update("delete from lc_proc_factory_bind where proc_factory_id = ?", id);

        int n = 0;
        for (Long sid : want) {
            Store s = storeMap.get(sid);
            if (s == null) continue;
            int def = wantDefault.contains(sid) ? 1 : 0;
            if (def == 1) {
                // 一个门店只有一个默认厂：把这店在别的厂上的默认标记清掉
                jdbc.update("update lc_proc_factory_bind set is_default = 0 "
                        + "where store_id = ? and proc_factory_id <> ?", sid, id);
            }
            jdbc.update("insert into lc_proc_factory_bind "
                            + "(proc_factory_id, tenant_id, store_id, store_name, is_default, status, created_at) "
                            + "values (?,?,?,?,?,'ACTIVE',now())",
                    id, s.getFactoryId(), s.getId(), s.getStoreName(), def);
            n++;
        }
        log.info("[SaaS加工厂] 绑定 factoryId={} -> {} 家门店，默认 {} 家", id, n, wantDefault.size());
        ra.addFlashAttribute("success", "已绑定 " + n + " 家门店");
        return "redirect:/admin/proc-factories";
    }

    @PostMapping("/{id}/toggle")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        ProcFactory f = procFactoryRepo.findById(id).orElse(null);
        if (f == null) {
            ra.addFlashAttribute("error", "加工厂不存在");
            return "redirect:/admin/proc-factories";
        }
        f.setStatus("ACTIVE".equals(f.getStatus()) ? "DISABLED" : "ACTIVE");
        procFactoryRepo.save(f);
        ra.addFlashAttribute("success", "已" + ("ACTIVE".equals(f.getStatus()) ? "启用" : "停用"));
        return "redirect:/admin/proc-factories";
    }

    private static String emptyToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
