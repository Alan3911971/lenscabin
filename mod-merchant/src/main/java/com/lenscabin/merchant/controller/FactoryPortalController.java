package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ProcFactory;
import com.lenscabin.common.entity.ProcFactoryBind;
import com.lenscabin.common.entity.ProcFactoryExtStore;
import com.lenscabin.common.entity.ProcFactoryJob;
import com.lenscabin.common.entity.ProcFactorySettle;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.ProcFactoryBindRepository;
import com.lenscabin.common.repository.ProcFactoryExtStoreRepository;
import com.lenscabin.common.repository.ProcFactoryJobRepository;
import com.lenscabin.common.repository.ProcFactoryRepository;
import com.lenscabin.common.repository.ProcFactorySettleRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 外发加工厂作业台（独立端）。
 *
 * <p><b>为什么单独一个 Controller</b>：门店端加工台（{@code /merchant/api/app/processing}）
 * 是「店看自己的单」，这里是「加工厂看各家门店送来的单」，主体不同、登录态不同。
 * 门店端只能推进到「已送厂」，之后的接单/加工/完工/交件都在这里做。</p>
 *
 * <p><b>数据怎么通</b>：不做数据同步，直接读写同一张 {@code lc_spectacle_order}。
 * 门店派单送厂时写入 {@code proc_factory_id}，加工厂端按这个字段拉自己的单；
 * 状态仍走 {@code processing_status}（SENT→ACCEPTED→PROCESSING→READY→SHIPPED），
 * 两端看到的是同一行。加工厂与门店的从属关系在 {@code lc_proc_factory_bind}。</p>
 *
 * <p><b>取件码</b>：门店派人到厂取镜时报码，厂里输码交件（READY→SHIPPED）。
 * 订单上有码就必须对码；历史单没码时放行但提示，不阻断现场。</p>
 */
@Slf4j
@Controller
@RequestMapping("/merchant/factory")
public class FactoryPortalController {

    private final SpectacleOrderRepository orderRepo;
    private final ProcFactoryRepository factoryRepo;
    private final ProcFactoryBindRepository bindRepo;
    private final ProcFactorySettleRepository settleRepo;
    /** 外协门店与自建单（平台外的店送来的活），月结要把它们一起算进来 */
    private final ProcFactoryExtStoreRepository extStoreRepo;
    private final ProcFactoryJobRepository jobRepo;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public FactoryPortalController(SpectacleOrderRepository orderRepo,
                                   ProcFactoryRepository factoryRepo,
                                   ProcFactoryBindRepository bindRepo,
                                   ProcFactorySettleRepository settleRepo,
                                   ProcFactoryExtStoreRepository extStoreRepo,
                                   ProcFactoryJobRepository jobRepo) {
        this.orderRepo = orderRepo;
        this.factoryRepo = factoryRepo;
        this.bindRepo = bindRepo;
        this.settleRepo = settleRepo;
        this.extStoreRepo = extStoreRepo;
        this.jobRepo = jobRepo;
    }

    // ==================== 登录 ====================

    @GetMapping("/login")
    public String loginPage(HttpSession session) {
        if (session.getAttribute("factoryId") != null) return "redirect:/merchant/factory/bench";
        return "factory/login";
    }

    @PostMapping("/login")
    public String login(@RequestParam(required = false) String account,
                        @RequestParam(required = false) String pwd,
                        HttpSession session, Model model) {
        String acc = account == null ? "" : account.trim();
        ProcFactory f = factoryRepo.findByLoginAccount(acc).orElse(null);
        if (f == null || !"ACTIVE".equals(f.getStatus())
                || pwd == null || !encoder.matches(pwd, f.getLoginPwd())) {
            model.addAttribute("error", "账号或密码不对，或该加工厂已停用");
            model.addAttribute("account", acc);
            return "factory/login";
        }
        session.setAttribute("factoryId", f.getId());
        session.setAttribute("factoryName", f.getFactoryName());
        log.info("[加工厂登录] id={} name={}", f.getId(), f.getFactoryName());
        return "redirect:/merchant/factory/bench";
    }

    @GetMapping("/logout")
    public String logout(HttpSession session) {
        session.removeAttribute("factoryId");
        session.removeAttribute("factoryName");
        return "redirect:/merchant/factory/login";
    }

    // ==================== 作业台 ====================

    @GetMapping("/bench")
    public String bench(@RequestParam(defaultValue = "INCOMING") String tab,
                        HttpSession session, Model model) {
        Long fid = (Long) session.getAttribute("factoryId");
        if (fid == null) return "redirect:/merchant/factory/login";

        List<SpectacleOrder> all = orderRepo.findByProcFactoryIdOrderByCreatedAtDesc(fid);

        // 分桶：待接单（SENT）/ 加工中（ACCEPTED+PROCESSING）/ 待门店取件（READY）/ 已交件（SHIPPED）
        List<SpectacleOrder> incoming = new ArrayList<>();
        List<SpectacleOrder> doing = new ArrayList<>();
        List<SpectacleOrder> ready = new ArrayList<>();
        List<SpectacleOrder> done = new ArrayList<>();
        for (SpectacleOrder o : all) {
            if (isDead(o)) continue;
            String ps = o.getProcessingStatus();
            if ("SENT".equals(ps)) incoming.add(o);
            else if ("ACCEPTED".equals(ps) || "PROCESSING".equals(ps)) doing.add(o);
            else if ("READY".equals(ps)) ready.add(o);
            else if ("SHIPPED".equals(ps)) done.add(o);
        }

        List<SpectacleOrder> list;
        switch (tab) {
            case "DOING": list = doing; break;
            case "READY": list = ready; break;
            case "DONE": list = done; break;
            default: tab = "INCOMING"; list = incoming; break;
        }

        model.addAttribute("tab", tab);
        model.addAttribute("factoryName", session.getAttribute("factoryName"));
        model.addAttribute("rows", toRows(list));
        model.addAttribute("cntIncoming", incoming.size());
        model.addAttribute("cntDoing", doing.size());
        model.addAttribute("cntReady", ready.size());
        model.addAttribute("cntDone", done.size());
        model.addAttribute("boundStores", bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(fid, "ACTIVE"));
        model.addAttribute("pageTitle", "加工厂作业台");
        return "factory/bench";
    }

    /**
     * 作业台计数（App 轮询用，v1.0.3）。
     *
     * <p><b>为什么要有这个接口</b>：加工厂最难受的是「门店派了单，厂里不知道」——
     * 得自己隔一会儿下拉刷一次。壳里没有推送通道（FCM 在国内不可用、厂商推送要各平台 SDK
     * 且要审核），App 只能在前台时定时问一句。所以这里给一个极轻的 JSON：只有几个数字，
     * 不返回单据内容，一次几百字节。</p>
     *
     * <p><b>口径必须和 {@link #bench} 完全一致</b>：同样的 isDead 过滤、同样的
     * processingStatus 分桶。否则 App 提示「3 个新单」点进去只有 2 个，师傅就不信这个提醒了。</p>
     */
    @GetMapping("/api/pending")
    @ResponseBody
    public Map<String, Object> pendingCount(HttpSession session) {
        Map<String, Object> out = new LinkedHashMap<>();
        Long fid = (Long) session.getAttribute("factoryId");
        if (fid == null) {
            out.put("ok", false);      // 登录态没了：App 收到 false 就停止提醒，不再追问
            return out;
        }
        int incoming = 0, doing = 0, ready = 0;
        for (SpectacleOrder o : orderRepo.findByProcFactoryIdOrderByCreatedAtDesc(fid)) {
            if (isDead(o)) continue;
            String ps = o.getProcessingStatus();
            if ("SENT".equals(ps)) incoming++;
            else if ("ACCEPTED".equals(ps) || "PROCESSING".equals(ps)) doing++;
            else if ("READY".equals(ps)) ready++;
        }
        // 自建单（外协店）没有「派单」动作，录完就是 PENDING，同样属于「还没开工的活」
        int jobPending = (int) jobRepo.countByProcFactoryIdAndStatusIn(fid,
                java.util.Arrays.asList("PENDING"));
        out.put("ok", true);
        out.put("incoming", incoming);
        out.put("doing", doing);
        out.put("ready", ready);
        out.put("jobPending", jobPending);
        out.put("pending", incoming + jobPending);
        return out;
    }

    // ==================== 动作接口 ====================

    /** SENT → ACCEPTED 加工厂接单 */
    // ==================== 我的门店 · 结算单价 ====================

    /**
     * 加工厂给自己接活的每家门店设一个结算单价（元/副）：这副活做完，这家店付几元。
     *
     * <p><b>为什么价挂在绑定关系上</b>：谈价是「这家厂对这家店」谈的。
     * 同一家厂给旗舰店报 15、给 866 工厂店报 12 是常态，价格既不属于厂也不属于店，
     * 只属于这一对关系，所以落在 {@code lc_proc_factory_bind.unit_price}。</p>
     *
     * <p><b>这里只存单价</b>：不改门店订单上的 {@code processing_fee}。
     * 真正的钱走「月度对账」——按完工副数 × 单价一个月结一次。</p>
     */
    @GetMapping("/shops")
    public String shops(HttpSession session, Model model) {
        Long factoryId = (Long) session.getAttribute("factoryId");
        if (factoryId == null) return "redirect:/merchant/factory/login";
        ProcFactory f = factoryRepo.findById(factoryId).orElse(null);
        if (f == null || !"ACTIVE".equals(f.getStatus())) {
            session.removeAttribute("factoryId");
            return "redirect:/merchant/factory/login";
        }

        List<ProcFactoryBind> binds = bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(factoryId, "ACTIVE");

        // 每家店送来多少单：让厂方知道这店的量，谈价有个依据
        Map<Long, Long> cnt = new HashMap<>();
        for (SpectacleOrder o : orderRepo.findByProcFactoryIdOrderByCreatedAtDesc(factoryId)) {
            if (o.getStoreId() != null) cnt.merge(o.getStoreId(), 1L, Long::sum);
        }

        model.addAttribute("factoryName", f.getFactoryName());
        model.addAttribute("binds", binds);
        model.addAttribute("orderCnt", cnt);

        // 外协门店：平台外的店，加工厂自己录进来接活。数量按自建单算，作废的不计。
        // 这里把停用的也列出来：停用后如果不显示，就再也点不到「重新启用」。
        List<ProcFactoryExtStore> exts = extStoreRepo.findByProcFactoryIdOrderByIdAsc(factoryId);
        Map<Long, Long> extCnt = new HashMap<>();
        for (com.lenscabin.common.entity.ProcFactoryJob j : jobRepo.findByProcFactoryIdOrderByIdDesc(factoryId)) {
            if ("CANCELLED".equals(j.getStatus())) continue;
            extCnt.merge(j.getExtStoreId(), 1L, Long::sum);
        }
        model.addAttribute("extStores", exts);
        model.addAttribute("extJobCnt", extCnt);

        // 注意：mod-merchant 的 thymeleaf prefix 已是 classpath:/templates/merchant/，
        // 这里只能写相对 prefix 的路径，写成 merchant/factory/shops 会 500。
        return "factory/shops";
    }

    // ==================== 外协门店（平台外的店） ====================

    /**
     * 新增或修改一家外协门店。
     *
     * <p>id 为空＝新增，否则＝编辑。店名在同厂内唯一（建表有唯一键）：
     * 同一家厂里两家同名店会让月结无法区分，所以这里先查再存，给一句人话提示。</p>
     */
    @PostMapping("/shops/ext/save")
    public String saveExtStore(@RequestParam(required = false) Long id,
                               @RequestParam String storeName,
                               @RequestParam(required = false) String contact,
                               @RequestParam(required = false) String phone,
                               @RequestParam(required = false) String unitPrice,
                               @RequestParam(required = false) String priceNote,
                               @RequestParam(required = false) String remark,
                               HttpSession session, RedirectAttributes ra) {
        Long factoryId = currentFactory(session);
        if (factoryId == null) return "redirect:/merchant/factory/login";

        String name = storeName == null ? "" : storeName.trim();
        if (name.isEmpty()) {
            ra.addFlashAttribute("err", "店名不能空");
            return "redirect:/merchant/factory/shops";
        }
        if (name.length() > 100) {
            ra.addFlashAttribute("err", "店名太长（100 字以内）");
            return "redirect:/merchant/factory/shops";
        }

        ProcFactoryExtStore cur = extStoreRepo.findByProcFactoryIdAndStoreName(factoryId, name);
        if (cur != null && (id == null || !cur.getId().equals(id))) {
            ra.addFlashAttribute("err", "你厂名下有同名门店「" + name + "」，换个名字或直接改那一家");
            return "redirect:/merchant/factory/shops";
        }

        ProcFactoryExtStore e;
        if (id != null) {
            e = extStoreRepo.findByIdAndProcFactoryId(id, factoryId);
            if (e == null) {
                ra.addFlashAttribute("err", "这家外协门店不在你厂名下");
                return "redirect:/merchant/factory/shops";
            }
        } else {
            e = new ProcFactoryExtStore();
            e.setProcFactoryId(factoryId);
            e.setStatus("ACTIVE");
        }
        e.setStoreName(name);
        e.setContact(trimOrNull(contact));
        e.setPhone(trimOrNull(phone));
        e.setPriceNote(trimOrNull(priceNote));
        e.setRemark(trimOrNull(remark));

        String p = unitPrice == null ? "" : unitPrice.trim();
        if (p.isEmpty()) {
            e.setUnitPrice(null);
        } else {
            try {
                BigDecimal v = new BigDecimal(p);
                if (v.signum() < 0 || v.compareTo(new BigDecimal("99999")) > 0) {
                    ra.addFlashAttribute("err", "单价要在 0 ~ 99999 之间");
                    return "redirect:/merchant/factory/shops";
                }
                e.setUnitPrice(v.setScale(2, RoundingMode.HALF_UP));
            } catch (NumberFormatException ex) {
                ra.addFlashAttribute("err", "单价填数字，比如 15 或 12.5");
                return "redirect:/merchant/factory/shops";
            }
        }
        e.setUpdatedAt(LocalDateTime.now());
        extStoreRepo.save(e);

        ra.addFlashAttribute("ok", "外协门店「" + name + "」已保存"
                + (e.getUnitPrice() == null ? "，记得设结算单价" : "，结算单价 ¥" + e.getUnitPrice().toPlainString() + "/副"));
        log.info("[加工厂] 外协门店保存 factoryId={} id={} name={} price={}",
                factoryId, e.getId(), name, e.getUnitPrice());
        return "redirect:/merchant/factory/shops";
    }

    /**
     * 停用一家外协门店。
     *
     * <p>不物理删除：这家店的历史加工单和已结算的账都还挂着它的 id，
     * 删了记录会让历史账单指空。停用只是从新建单的下拉里消失。</p>
     */
    @PostMapping("/shops/ext/toggle")
    public String toggleExtStore(@RequestParam Long id, HttpSession session, RedirectAttributes ra) {
        Long factoryId = currentFactory(session);
        if (factoryId == null) return "redirect:/merchant/factory/login";

        ProcFactoryExtStore e = extStoreRepo.findByIdAndProcFactoryId(id, factoryId);
        if (e == null) {
            ra.addFlashAttribute("err", "这家外协门店不在你厂名下");
            return "redirect:/merchant/factory/shops";
        }
        boolean on = "ACTIVE".equals(e.getStatus());
        e.setStatus(on ? "DISABLED" : "ACTIVE");
        e.setUpdatedAt(LocalDateTime.now());
        extStoreRepo.save(e);
        ra.addFlashAttribute("ok", "「" + e.getStoreName() + "」已" + (on ? "停用" : "重新启用"));
        log.info("[加工厂] 外协门店{} factoryId={} id={} name={}",
                on ? "停用" : "启用", factoryId, e.getId(), e.getStoreName());
        return "redirect:/merchant/factory/shops";
    }

    /** 保存某家门店的结算单价与备注。bindId 必须属于当前登录的厂。 */
    @PostMapping("/shops/price")
    public String savePrice(@RequestParam Long bindId,
                            @RequestParam(required = false) String unitPrice,
                            @RequestParam(required = false) String priceNote,
                            HttpSession session, RedirectAttributes ra) {
        Long factoryId = (Long) session.getAttribute("factoryId");
        if (factoryId == null) return "redirect:/merchant/factory/login";

        ProcFactoryBind b = bindRepo.findById(bindId).orElse(null);
        if (b == null || !factoryId.equals(b.getProcFactoryId())) {
            ra.addFlashAttribute("err", "这条门店关系不在你厂名下");
            return "redirect:/merchant/factory/shops";
        }

        String p = unitPrice == null ? "" : unitPrice.trim();
        if (p.isEmpty()) {
            b.setUnitPrice(null);
        } else {
            try {
                BigDecimal v = new BigDecimal(p);
                if (v.signum() < 0 || v.compareTo(new BigDecimal("99999")) > 0) {
                    ra.addFlashAttribute("err", "单价要在 0 ~ 99999 之间");
                    return "redirect:/merchant/factory/shops";
                }
                b.setUnitPrice(v.setScale(2, RoundingMode.HALF_UP));
            } catch (NumberFormatException ex) {
                ra.addFlashAttribute("err", "单价填数字，比如 15 或 12.5");
                return "redirect:/merchant/factory/shops";
            }
        }
        b.setPriceNote(priceNote == null || priceNote.trim().isEmpty() ? null : priceNote.trim());
        bindRepo.save(b);

        ra.addFlashAttribute("ok", "「" + b.getStoreName() + "」的结算单价已保存");
        log.info("[加工厂] 单价更新 factoryId={} store={} price={}",
                factoryId, b.getStoreName(), b.getUnitPrice());
        return "redirect:/merchant/factory/shops";
    }

    // ==================== 月度结账 ====================

    private static final List<String> BILL_EXCLUDE = Arrays.asList("CANCELLED", "REFUNDED", "CLOSED");

    /** 月份参数容错：认不出就落到本月，避免手输 URL 直接把页面打崩。 */
    private String normMonth(String month) {
        try {
            if (month != null && month.trim().length() >= 7) {
                return java.time.YearMonth.parse(month.trim().substring(0, 7)).toString();
            }
        } catch (Exception ignore) { /* 落到本月 */ }
        return java.time.YearMonth.now().toString();
    }

    /**
     * 月度对账：这是「加工厂跟门店结账」，不是给门店看的报价。
     *
     * <p>口径：按 {@code processingEndAt} 落月 —— 这张单是哪个月做完的，
     * 就进哪个月的账。单价取厂自己给这家店设的结算价，一副一个价。</p>
     *
     * <p>已结的月份显示快照值（副数/单价/金额都不再随订单变化），
     * 这是对账要的：结过的账不能被后来的退款、改价悄悄改写。</p>
     */
    @GetMapping("/bill")
    public String bill(@RequestParam(required = false) String month, HttpSession session, Model model) {
        Long factoryId = currentFactory(session);
        if (factoryId == null) return "redirect:/merchant/factory/login";
        ProcFactory f = factoryRepo.findById(factoryId).orElse(null);
        if (f == null || !"ACTIVE".equals(f.getStatus())) {
            session.removeAttribute("factoryId");
            return "redirect:/merchant/factory/login";
        }

        String m = normMonth(month);
        java.time.YearMonth ym = java.time.YearMonth.parse(m);
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.plusMonths(1).atDay(1).atStartOfDay();

        Map<Long, Integer> qtyByStore = countDone(factoryId, from, to);

        List<ProcFactoryBind> binds = bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(factoryId, "ACTIVE");
        // 外协店不筛 ACTIVE：店停用或换了东家，当月已经做完的活照样得能结账。
        // 但没做过活也没结过账的店不进行，否则账单会被一堆零单店刷满（见下方 continue）。
        List<ProcFactoryExtStore> exts = extStoreRepo.findByProcFactoryIdOrderByIdAsc(factoryId);

        // 键带上类型：平台门店 id 与外协店 id 各有各的序列，不加类型会串账
        Map<String, ProcFactorySettle> settled = new HashMap<>();
        for (ProcFactorySettle st : settleRepo.findByProcFactoryIdAndSettleMonth(factoryId, m)) {
            settled.put(st.getStoreType() + ":" + st.getStoreId(), st);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        int totalQty = 0;
        int totalSettledQty = 0;
        int unpricedStores = 0;

        for (ProcFactoryBind b : binds) {
            ProcFactorySettle st = settled.get("PLATFORM:" + b.getStoreId());
            int qty;
            BigDecimal price;
            BigDecimal amount;
            if (st != null) {                       // 已结：用快照，不信实时
                qty = st.getQty() == null ? 0 : st.getQty();
                price = st.getUnitPrice();
                amount = st.getAmount();
                totalSettledQty += qty;
            } else {
                qty = qtyByStore.getOrDefault(b.getStoreId(), 0);
                price = b.getUnitPrice();
                amount = price == null ? null
                        : price.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
                if (price == null && qty > 0) unpricedStores++;
            }
            totalQty += qty;
            if (amount != null) totalAmount = totalAmount.add(amount);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("storeType", "PLATFORM");
            row.put("storeId", b.getStoreId());
            row.put("storeName", b.getStoreName() == null ? ("门店#" + b.getStoreId()) : b.getStoreName());
            row.put("qty", qty);
            row.put("unitPrice", price);
            row.put("amount", amount);
            row.put("settled", st != null);
            row.put("settledAt", st == null ? null : st.getSettledAt());
            rows.add(row);
        }

        // 外协门店：副数来自自建加工单（一单可能 2 副，所以是 sum(qty) 不是 count）
        Map<Long, Integer> extQty = new HashMap<>();
        for (Object[] arr : jobRepo.sumDoneQtyByExtStore(factoryId, from, to)) {
            if (arr == null || arr.length < 2 || arr[0] == null) continue;
            extQty.put(((Number) arr[0]).longValue(), arr[1] == null ? 0 : ((Number) arr[1]).intValue());
        }
        for (ProcFactoryExtStore e : exts) {
            ProcFactorySettle st = settled.get("EXTERNAL:" + e.getId());
            // 没结过账、这个月也一副没做（含已停用的店）：不出行
            if (st == null && extQty.getOrDefault(e.getId(), 0) == 0) continue;
            int qty;
            BigDecimal price;
            BigDecimal amount;
            if (st != null) {
                qty = st.getQty() == null ? 0 : st.getQty();
                price = st.getUnitPrice();
                amount = st.getAmount();
                totalSettledQty += qty;
            } else {
                qty = extQty.getOrDefault(e.getId(), 0);
                price = e.getUnitPrice();
                amount = price == null ? null
                        : price.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
                if (price == null && qty > 0) unpricedStores++;
            }
            totalQty += qty;
            if (amount != null) totalAmount = totalAmount.add(amount);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("storeType", "EXTERNAL");
            row.put("storeId", e.getId());
            row.put("storeName", e.getStoreName());
            row.put("qty", qty);
            row.put("unitPrice", price);
            row.put("amount", amount);
            row.put("settled", st != null);
            row.put("settledAt", st == null ? null : st.getSettledAt());
            rows.add(row);
        }

        model.addAttribute("factoryName", f.getFactoryName());
        model.addAttribute("month", m);
        model.addAttribute("prevMonth", ym.minusMonths(1).toString());
        model.addAttribute("nextMonth", ym.plusMonths(1).toString());
        model.addAttribute("rows", rows);
        model.addAttribute("totalQty", totalQty);
        model.addAttribute("totalAmount", totalAmount);
        model.addAttribute("settledQty", totalSettledQty);
        model.addAttribute("unpricedStores", unpricedStores);
        model.addAttribute("isCurrentMonth", m.equals(java.time.YearMonth.now().toString()));
        return "factory/bill";
    }

    /**
     * 对账明细：这家店这个月到底做了哪几副，逐单列出来。
     *
     * <p><b>为什么必须有这一页</b>：账单上只有「¥10.00 × 1 = ¥10.00」，
     * 门店老板拿着一句「这个月是几副」就能吵起来——加工费是按副结的，
     * 说少了、说多了都得有据可查。加工厂把这一页给对方看，或者自己核，
     * 靠的是单号 + 顾客 + 镜架 + 完工日期，不是系统里一个数字。</p>
     *
     * <p><b>口径必须与账单页一致</b>：平台单按 {@code processingEndAt} 落月（
     * {@code findDoneInMonth} + 排除取消/退款/关闭），外协单按 {@code endAt} 落月
     * （DONE/DELIVERED）。两边都按完工时间算，否则明细与账单会差出几副。</p>
     *
     * <p><b>已结的月份</b>：金额/副数显示结算快照，明细照常列（留痕），
     * 并在两者对不上时明确提示——那说明结账后单据被改过，得人工核。</p>
     */
    @GetMapping("/bill/detail")
    public String billDetail(@RequestParam(required = false) String month,
                             @RequestParam(required = false, defaultValue = "PLATFORM") String storeType,
                             @RequestParam(required = false) Long storeId,
                             HttpSession session, Model model, RedirectAttributes ra) {
        Long factoryId = currentFactory(session);
        if (factoryId == null) return "redirect:/merchant/factory/login";
        ProcFactory f = factoryRepo.findById(factoryId).orElse(null);
        if (f == null || !"ACTIVE".equals(f.getStatus())) {
            session.removeAttribute("factoryId");
            return "redirect:/merchant/factory/login";
        }
        if (storeId == null) {
            ra.addFlashAttribute("err", "没指定是哪家店");
            return "redirect:/merchant/factory/bill";
        }

        String m = normMonth(month);
        String type = "EXTERNAL".equalsIgnoreCase(storeType) ? "EXTERNAL" : "PLATFORM";
        java.time.YearMonth ym = java.time.YearMonth.parse(m);
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.plusMonths(1).atDay(1).atStartOfDay();

        List<Map<String, Object>> rows = new ArrayList<>();
        String storeName;
        BigDecimal price;
        int qty = 0;

        if ("EXTERNAL".equals(type)) {
            ProcFactoryExtStore e = extStoreRepo.findByIdAndProcFactoryId(storeId, factoryId);
            if (e == null) {
                ra.addFlashAttribute("err", "这家外协门店不在你厂名下");
                return "redirect:/merchant/factory/bill?month=" + m;
            }
            storeName = e.getStoreName();
            price = e.getUnitPrice();
            for (ProcFactoryJob j : jobRepo.findDoneByExtStoreInMonth(factoryId, storeId, from, to)) {
                int q = j.getQty() == null ? 1 : j.getQty();
                qty += q;
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("no", j.getJobNo());
                r.put("customer", j.getCustomerName() == null ? "—" : j.getCustomerName());
                r.put("product", jobProduct(j));
                r.put("qty", q);
                r.put("code", j.getPickupCode());
                r.put("endAt", j.getEndAt() == null ? "" : j.getEndAt().toLocalDate().toString());
                r.put("status", "DELIVERED".equals(j.getStatus()) ? "已交件" : "已完工");
                r.put("id", j.getId());
                rows.add(r);
            }
        } else {
            ProcFactoryBind bind = null;
            for (ProcFactoryBind b : bindRepo.findByProcFactoryIdOrderByStoreIdAsc(factoryId)) {
                if (storeId.equals(b.getStoreId())) { bind = b; break; }
            }
            storeName = bind != null && bind.getStoreName() != null
                    ? bind.getStoreName() : ("门店#" + storeId);
            price = bind == null ? null : bind.getUnitPrice();
            for (SpectacleOrder o : orderRepo.findDoneInMonth(factoryId, from, to)) {
                if (o.getStatus() != null && BILL_EXCLUDE.contains(o.getStatus())) continue;
                if (!storeId.equals(o.getStoreId())) continue;
                qty += 1;                       // 平台单按副卖：一单一副
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("no", o.getOrderNo());
                r.put("customer", o.getReceiverName() == null ? "—" : o.getReceiverName());
                r.put("product", composeProduct(o));
                r.put("qty", 1);
                r.put("code", o.getPickupCode());
                r.put("endAt", o.getProcessingEndAt() == null ? "" : o.getProcessingEndAt().toLocalDate().toString());
                r.put("status", cn(o.getProcessingStatus()));
                r.put("id", o.getId());
                rows.add(r);
            }
        }

        // 已结：金额与副数以快照为准（结过的账不随后来的数据改动）
        ProcFactorySettle st = settleRepo
                .findByProcFactoryIdAndStoreTypeAndStoreIdAndSettleMonth(factoryId, type, storeId, m);
        boolean settled = st != null;
        int billQty = settled && st.getQty() != null ? st.getQty() : qty;
        BigDecimal billPrice = settled ? st.getUnitPrice() : price;
        BigDecimal billAmount = settled ? st.getAmount()
                : (billPrice == null ? null
                : billPrice.multiply(BigDecimal.valueOf(billQty)).setScale(2, RoundingMode.HALF_UP));

        model.addAttribute("factoryName", f.getFactoryName());
        model.addAttribute("month", m);
        model.addAttribute("storeType", type);
        model.addAttribute("storeId", storeId);
        model.addAttribute("storeName", storeName);
        model.addAttribute("rows", rows);
        model.addAttribute("listQty", qty);
        model.addAttribute("billQty", billQty);
        model.addAttribute("price", billPrice);
        model.addAttribute("amount", billAmount);
        model.addAttribute("settled", settled);
        model.addAttribute("settledAt", settled ? st.getSettledAt() : null);
        // 明细副数与账面不一致 → 结账后单据被改过，页面上要提示去核
        model.addAttribute("qtyMismatch", settled && qty != billQty);
        return "factory/bill-detail";
    }

    /** 标记「这家店这个月已结」：把副数、单价、金额快照进结算表。 */
    @PostMapping("/bill/settle")
    public String settle(@RequestParam String month,
                         @RequestParam Long storeId,
                         @RequestParam(required = false, defaultValue = "PLATFORM") String storeType,
                         @RequestParam(required = false) String remark,
                         HttpSession session, RedirectAttributes ra) {
        Long factoryId = currentFactory(session);
        if (factoryId == null) return "redirect:/merchant/factory/login";
        String m = normMonth(month);
        String type = "EXTERNAL".equalsIgnoreCase(storeType) ? "EXTERNAL" : "PLATFORM";
        String backUrl = "redirect:/merchant/factory/bill?month=" + m;

        if (settleRepo.findByProcFactoryIdAndStoreTypeAndStoreIdAndSettleMonth(factoryId, type, storeId, m) != null) {
            ra.addFlashAttribute("err", "这家店 " + m + " 已经结过了");
            return backUrl;
        }

        String storeName;
        BigDecimal price;
        int qty;
        java.time.YearMonth ym = java.time.YearMonth.parse(m);
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.plusMonths(1).atDay(1).atStartOfDay();

        if ("EXTERNAL".equals(type)) {
            ProcFactoryExtStore e = extStoreRepo.findByIdAndProcFactoryId(storeId, factoryId);
            if (e == null) {
                ra.addFlashAttribute("err", "这家外协门店不在你厂名下");
                return backUrl;
            }
            storeName = e.getStoreName();
            price = e.getUnitPrice();
            qty = 0;
            for (Object[] arr : jobRepo.sumDoneQtyByExtStore(factoryId, from, to)) {
                if (arr != null && arr[0] != null && ((Number) arr[0]).longValue() == storeId) {
                    qty = arr[1] == null ? 0 : ((Number) arr[1]).intValue();
                    break;
                }
            }
        } else {
            ProcFactoryBind bind = null;
            for (ProcFactoryBind b : bindRepo.findByProcFactoryIdAndStatusOrderByStoreIdAsc(factoryId, "ACTIVE")) {
                if (b.getStoreId() != null && b.getStoreId().equals(storeId)) { bind = b; break; }
            }
            if (bind == null) {
                ra.addFlashAttribute("err", "这家门店不在你厂名下");
                return backUrl;
            }
            storeName = bind.getStoreName();
            price = bind.getUnitPrice();
            qty = countDone(factoryId, from, to).getOrDefault(storeId, 0);
        }

        if (price == null) {
            ra.addFlashAttribute("err", "「" + storeName + "」还没设结算单价，先去「我的门店」定好每副几元");
            return backUrl;
        }
        if (qty <= 0) {
            ra.addFlashAttribute("err", "「" + storeName + "」" + m + " 没有完工的活，不用结");
            return backUrl;
        }

        ProcFactorySettle st = new ProcFactorySettle();
        st.setProcFactoryId(factoryId);
        st.setStoreType(type);
        st.setStoreId(storeId);
        st.setStoreName(storeName);
        st.setSettleMonth(m);
        st.setUnitPrice(price);
        st.setQty(qty);
        st.setAmount(price.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP));
        st.setStatus("SETTLED");
        st.setRemark(remark == null || remark.trim().isEmpty() ? null : remark.trim());
        st.setSettledAt(LocalDateTime.now());
        settleRepo.save(st);

        ra.addFlashAttribute("ok", "「" + storeName + "」" + m + " 已结：" + qty + " 副 × ¥"
                + price.toPlainString() + " = ¥" + st.getAmount().toPlainString());
        log.info("[加工厂] 月结 factoryId={} type={} store={} month={} qty={} amount={}",
                factoryId, type, storeName, m, qty, st.getAmount());
        return backUrl;
    }

    /** 某厂某月各门店完工副数（排除取消/退款/关闭） */
    private Map<Long, Integer> countDone(Long factoryId, LocalDateTime from, LocalDateTime to) {
        Map<Long, Integer> qtyByStore = new HashMap<>();
        for (SpectacleOrder o : orderRepo.findDoneInMonth(factoryId, from, to)) {
            if (o.getStatus() != null && BILL_EXCLUDE.contains(o.getStatus())) continue;
            if (o.getStoreId() != null) qtyByStore.merge(o.getStoreId(), 1, Integer::sum);
        }
        return qtyByStore;
    }

    private Long currentFactory(HttpSession session) {
        return (Long) session.getAttribute("factoryId");
    }

    private String trimOrNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    @PostMapping("/api/accept")
    @ResponseBody
    public Map<String, Object> accept(@RequestParam Long orderId, HttpSession session) {
        return move(session, orderId, "SENT", "ACCEPTED", 40, null);
    }

    /** ACCEPTED → PROCESSING 开始加工 */
    @PostMapping("/api/start")
    @ResponseBody
    public Map<String, Object> start(@RequestParam Long orderId, HttpSession session) {
        return move(session, orderId, "ACCEPTED", "PROCESSING", 50,
                o -> o.setProcessingStartAt(LocalDateTime.now()));
    }

    /** PROCESSING → READY 加工完成，等门店来取 */
    @PostMapping("/api/finish")
    @ResponseBody
    public Map<String, Object> finish(@RequestParam Long orderId, HttpSession session) {
        return move(session, orderId, "PROCESSING", "READY", 100,
                o -> o.setProcessingEndAt(LocalDateTime.now()));
    }

    /**
     * READY → SHIPPED 门店凭取件码把镜取走。
     * 有码必须对码；历史单没码时放行（现场不能因为系统没数据卡住）。
     */
    @PostMapping("/api/handover")
    @ResponseBody
    public Map<String, Object> handover(@RequestParam Long orderId,
                                        @RequestParam(required = false) String pickupCode,
                                        HttpSession session) {
        Long fid = factoryId(session);
        if (fid == null) return err(401, "登录已失效，请重新登录");

        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null || !fid.equals(o.getProcFactoryId())) return err(404, "这单不在你厂名下");
        if (!"READY".equals(o.getProcessingStatus())) return err(400, "这单还没加工完成，不能交件");

        String want = o.getPickupCode();
        String got = pickupCode == null ? "" : pickupCode.trim();
        if (want != null && !want.trim().isEmpty() && !want.trim().equalsIgnoreCase(got)) {
            return err(400, "取件码不对");
        }

        o.setProcessingStatus("SHIPPED");
        o.setProcessingProgress(100);
        o.setProcessingNode("SHIPPED");
        orderRepo.save(o);
        log.info("[加工厂交件] factoryId={} orderId={} orderNo={}", fid, o.getId(), o.getOrderNo());

        Map<String, Object> r = ok("已交件");
        r.put("noCode", want == null || want.trim().isEmpty());
        return r;
    }

    /** 修改手机号/备注之类的现场补充，暂不做，留占位避免前端 404 */

    // ==================== 内部 ====================

    private interface Hook { void apply(SpectacleOrder o); }

    private Map<String, Object> move(HttpSession session, Long orderId, String from, String to,
                                     int progress, Hook hook) {
        Long fid = factoryId(session);
        if (fid == null) return err(401, "登录已失效，请重新登录");

        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null || !fid.equals(o.getProcFactoryId())) return err(404, "这单不在你厂名下");
        if (!from.equals(o.getProcessingStatus())) {
            return err(400, "状态已变（当前 " + cn(o.getProcessingStatus()) + "），刷新看看");
        }
        o.setProcessingStatus(to);
        o.setProcessingProgress(progress);
        o.setProcessingNode(to);
        o.setProcessorName(session.getAttribute("factoryName") == null
                ? "外发加工厂" : String.valueOf(session.getAttribute("factoryName")));
        if (hook != null) hook.apply(o);
        orderRepo.save(o);
        log.info("[加工厂推进] factoryId={} orderId={} {}->{}", fid, o.getId(), from, to);
        return ok("已更新");
    }

    private Long factoryId(HttpSession session) {
        Object v = session.getAttribute("factoryId");
        return v instanceof Long ? (Long) v : null;
    }

    private boolean isDead(SpectacleOrder o) {
        String st = o.getStatus();
        return "CANCELLED".equals(st) || "REFUNDED".equals(st) || "CLOSED".equals(st);
    }

    private static String cn(String ps) {
        if (ps == null) return "—";
        switch (ps) {
            case "PENDING": return "待送厂";
            case "SENT": return "已送厂";
            case "ACCEPTED": return "加工厂接单";
            case "PROCESSING": return "加工中";
            case "READY": return "待取镜";
            case "SHIPPED": return "已交件";
            default: return ps;
        }
    }

    private List<Map<String, Object>> toRows(List<SpectacleOrder> list) {
        Map<Long, String> storeNames = new HashMap<>();
        for (ProcFactoryBind b : bindRepo.findAll()) {
            if (b.getStoreId() != null && b.getStoreName() != null) storeNames.put(b.getStoreId(), b.getStoreName());
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SpectacleOrder o : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", o.getId());
            m.put("orderNo", o.getOrderNo());
            m.put("customer", o.getReceiverName() == null ? "—" : o.getReceiverName());
            m.put("product", composeProduct(o));
            m.put("pickupCode", o.getPickupCode());
            m.put("status", cn(o.getProcessingStatus()));
            m.put("statusRaw", o.getProcessingStatus());
            m.put("storeName", storeNames.getOrDefault(o.getStoreId(), "门店#" + o.getStoreId()));
            m.put("createdAt", o.getCreatedAt() == null ? "" :
                    o.getCreatedAt().toLocalDate().toString());
            m.put("notes", o.getNotes());
            m.put("prepPhotoUrl", o.getPrepPhotoUrl());
            rows.add(m);
        }
        return rows;
    }

    private String composeProduct(SpectacleOrder o) {        StringBuilder sb = new StringBuilder();
        if (o.getFrameName() != null && !o.getFrameName().isEmpty()) sb.append(o.getFrameName());
        if (o.getLensName() != null && !o.getLensName().isEmpty()) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(o.getLensName());
        }
        return sb.length() == 0 ? "—" : sb.toString();
    }

    /** 外协单的「镜架 + 镜片」，与平台单的 composeProduct 同一种拼法 */
    private String jobProduct(ProcFactoryJob j) {
        StringBuilder sb = new StringBuilder();
        if (j.getFrameDesc() != null && !j.getFrameDesc().isEmpty()) sb.append(j.getFrameDesc());
        if (j.getLensDesc() != null && !j.getLensDesc().isEmpty()) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(j.getLensDesc());
        }
        return sb.length() == 0 ? "—" : sb.toString();
    }

    private Map<String, Object> ok(String msg) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("message", msg);
        return r;
    }

    private Map<String, Object> err(int code, String msg) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("code", code);
        r.put("message", msg);
        return r;
    }
}
