package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.ProcFactory;
import com.lenscabin.common.entity.ProcFactoryExtStore;
import com.lenscabin.common.entity.ProcFactoryJob;
import com.lenscabin.common.repository.ProcFactoryExtStoreRepository;
import com.lenscabin.common.repository.ProcFactoryJobRepository;
import com.lenscabin.common.repository.ProcFactoryRepository;
import com.lenscabin.common.repository.ProcFactorySettleRepository;
import com.lenscabin.saas.service.ModelRouterService;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 加工厂「外协单」：平台外的店把活送到厂里，厂自己录单、加工、交件（2026-12-01）。
 *
 * <p><b>为什么要这套东西</b>：平台内的单，门店在 App 里开单 → 派单 → 厂接单，参数由门店录。
 * 但真实工厂大量接的是「隔壁眼镜店」的活，那些店不在平台里，没有订单可接，
 * 只能由厂里自己在现场录一张单。没有这张单，厂就记不了账、月结也没依据。</p>
 *
 * <p><b>录单靠拍</b>：门店送活常带一张手写加工单或验光单。拍照 → 视觉模型读出姓名、
 * 镜架镜片、左右眼球镜/柱镜/轴位/瞳距 → 回填表单。<b>回填后必须人工核对再保存</b>：
 * 度数是配镜的命门，机器读错直接落库会把镜片磨废，所以识别只做「省打字」，
 * 不做「自动落单」。{@code ocrText} 留原文，事后能查当时读到了什么。</p>
 */
@Slf4j
@Controller
@RequestMapping("/merchant/factory")
public class FactoryJobController {

    private final ProcFactoryJobRepository jobRepo;
    private final ProcFactoryExtStoreRepository extRepo;
    private final ProcFactoryRepository factoryRepo;
    /** 撤销完工/作废要看这单所在月份有没有结过账——结过的账不能靠改单子回头改写 */
    private final ProcFactorySettleRepository settleRepo;
    private final ModelRouterService modelRouter;
    private final ObjectMapper om;

    /** 与门店端识别共用同一个上传根目录，这样 /merchant/ai-files/** 一条静态映射就够 */
    @Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String aiUploadDir;

    /** 模型只吃绝对 http(s) 地址，相对路径会被网关 400（坑 #197） */
    @Value("${app.public.base:https://lenscabin.com}")
    private String publicBase;

    public FactoryJobController(ProcFactoryJobRepository jobRepo,
                               ProcFactoryExtStoreRepository extRepo,
                               ProcFactoryRepository factoryRepo,
                               ProcFactorySettleRepository settleRepo,
                               ModelRouterService modelRouter,
                               ObjectMapper om) {
        this.jobRepo = jobRepo;
        this.extRepo = extRepo;
        this.factoryRepo = factoryRepo;
        this.settleRepo = settleRepo;
        this.modelRouter = modelRouter;
        this.om = om;
    }

    // ==================== 列表 ====================

    @GetMapping("/jobs")
    public String jobs(@RequestParam(defaultValue = "PENDING") String tab,
                       @RequestParam(required = false) String q,
                       HttpSession session, Model model) {
        Long fid = factoryId(session);
        if (fid == null) return "redirect:/merchant/factory/login";

        String kw = q == null ? "" : q.trim();
        List<ProcFactoryJob> all = jobRepo.findByProcFactoryIdOrderByIdDesc(fid);
        Map<String, Integer> cnt = new LinkedHashMap<>();
        for (String k : new String[]{"PENDING", "DOING", "DONE", "DELIVERED"}) cnt.put(k, 0);
        List<ProcFactoryJob> list = new ArrayList<>();
        for (ProcFactoryJob j : all) {
            String st = j.getStatus();
            cnt.merge(st, 1, Integer::sum);
            if ("ALL".equals(tab) || tab.equals(st)) {
                // 作废的不进列表；按关键词再筛一道（单号/顾客/手机/店名/镜架）
                if (!"CANCELLED".equals(st) && hit(j, kw)) list.add(j);
            }
        }

        model.addAttribute("factoryName", session.getAttribute("factoryName"));
        model.addAttribute("tab", tab);
        model.addAttribute("q", kw);
        model.addAttribute("rows", list);
        model.addAttribute("cnt", cnt);
        model.addAttribute("hasStore", !extRepo.findByProcFactoryIdAndStatusOrderByIdAsc(fid, "ACTIVE").isEmpty());
        return "factory/jobs";
    }

    /** 列表搜索：单量上来以后，找「王小明那单」比按 tab 翻页快得多 */
    private boolean hit(ProcFactoryJob j, String kw) {
        if (kw.isEmpty()) return true;
        String k = kw.toLowerCase();
        return like(j.getJobNo(), k) || like(j.getCustomerName(), k) || like(j.getCustomerPhone(), k)
                || like(j.getStoreName(), k) || like(j.getFrameDesc(), k);
    }

    private boolean like(String s, String k) {
        return s != null && s.toLowerCase().contains(k);
    }

    // ==================== 新建 / 编辑 ====================

    @GetMapping("/jobs/new")
    public String newJob(@RequestParam(required = false) Long id,
                         @RequestParam(required = false) Long storeId,
                         HttpSession session, Model model) {
        Long fid = factoryId(session);
        if (fid == null) return "redirect:/merchant/factory/login";

        List<ProcFactoryExtStore> stores = new ArrayList<>(extRepo.findByProcFactoryIdAndStatusOrderByIdAsc(fid, "ACTIVE"));
        ProcFactoryJob job = null;
        if (id != null) {
            job = jobRepo.findByIdAndProcFactoryId(id, fid);
            if (job == null) return "redirect:/merchant/factory/jobs";
            // 这单的店后来被停用了：编辑老单时也得能选回它，否则下拉空着、一保存就报没选店
            final Long jStoreId = job.getExtStoreId();
            if (jStoreId != null && stores.stream().noneMatch(s -> jStoreId.equals(s.getId()))) {
                ProcFactoryExtStore old = extRepo.findByIdAndProcFactoryId(jStoreId, fid);
                if (old != null) stores.add(old);
            }
        }
        model.addAttribute("factoryName", session.getAttribute("factoryName"));
        model.addAttribute("job", job);
        model.addAttribute("stores", stores);
        model.addAttribute("presetStoreId", storeId);
        return "factory/job-edit";
    }

    @PostMapping("/jobs/save")
    public String saveJob(@RequestParam(required = false) Long id,
                          @RequestParam(required = false) Long extStoreId,
                          @RequestParam(required = false) String customerName,
                          @RequestParam(required = false) String customerPhone,
                          @RequestParam(required = false) String frameDesc,
                          @RequestParam(required = false) String lensDesc,
                          @RequestParam(required = false) String qty,
                          @RequestParam(required = false) String rSph,
                          @RequestParam(required = false) String rCyl,
                          @RequestParam(required = false) String rAxis,
                          @RequestParam(required = false) String rAdd,
                          @RequestParam(required = false) String rPd,
                          @RequestParam(required = false) String lSph,
                          @RequestParam(required = false) String lCyl,
                          @RequestParam(required = false) String lAxis,
                          @RequestParam(required = false) String lAdd,
                          @RequestParam(required = false) String lPd,
                          @RequestParam(required = false) String remark,
                          @RequestParam(required = false) String ocrImageUrl,
                          @RequestParam(required = false) String ocrText,
                          HttpSession session, RedirectAttributes ra) {
        Long fid = factoryId(session);
        if (fid == null) return "redirect:/merchant/factory/login";

        if (extStoreId == null) {   // 没选店时给中文提示，不要让 Spring 抛 400 白屏
            ra.addFlashAttribute("err", "先选一家店，再保存");
            return id != null ? "redirect:/merchant/factory/jobs/new?id=" + id
                              : "redirect:/merchant/factory/jobs/new";
        }
        ProcFactoryExtStore ext = extRepo.findByIdAndProcFactoryId(extStoreId, fid);
        if (ext == null) {
            ra.addFlashAttribute("err", "这家店不在你厂名下，先到「我的门店」加进来");
            return "redirect:/merchant/factory/jobs/new";
        }

        ProcFactoryJob job;
        if (id != null) {
            job = jobRepo.findByIdAndProcFactoryId(id, fid);
            if (job == null) return "redirect:/merchant/factory/jobs";
            if (!"PENDING".equals(job.getStatus())) {
                ra.addFlashAttribute("err", "这单已经开始加工了，度数不能再改；要改先作废重开");
                return "redirect:/merchant/factory/jobs";
            }
        } else {
            job = new ProcFactoryJob();
            job.setProcFactoryId(fid);
            job.setJobNo(nextJobNo(fid));
            job.setStatus("PENDING");
        }

        job.setExtStoreId(ext.getId());
        job.setStoreName(ext.getStoreName());
        job.setCustomerName(txt(customerName));
        job.setCustomerPhone(txt(customerPhone));
        job.setFrameDesc(txt(frameDesc));
        job.setLensDesc(txt(lensDesc));
        Integer q = integer(qty);
        job.setQty(q == null || q < 1 ? 1 : Math.min(q, 99));
        job.setRSph(dec(rSph)); job.setRCyl(dec(rCyl)); job.setRAxis(integer(rAxis));
        job.setRAdd(dec(rAdd)); job.setRPd(dec(rPd));
        job.setLSph(dec(lSph)); job.setLCyl(dec(lCyl)); job.setLAxis(integer(lAxis));
        job.setLAdd(dec(lAdd)); job.setLPd(dec(lPd));
        job.setRemark(txt(remark));
        if (txt(ocrImageUrl) != null) job.setOcrImageUrl(txt(ocrImageUrl));
        if (txt(ocrText) != null) job.setOcrText(txt(ocrText));
        job.setUpdatedAt(LocalDateTime.now());
        jobRepo.save(job);

        log.info("[外协单] 保存 factoryId={} jobNo={} store={} qty={}",
                fid, job.getJobNo(), job.getStoreName(), job.getQty());
        ra.addFlashAttribute("ok", "已保存 " + job.getJobNo() + " · " + job.getStoreName()
                + (job.getCustomerName() == null ? "" : " · " + job.getCustomerName()));
        return "redirect:/merchant/factory/jobs?tab=PENDING";
    }

    // ==================== 状态流转 ====================

    /**
     * 推进：start（待加工→加工中）、done（→已完工）、deliver（→已交件）、cancel（作废）。
     *
     * <p>完工时必须写 {@code endAt} —— 月结就是按这个时间落月的，
     * 漏写这单就永远结不到账。</p>
     */
    @PostMapping("/jobs/{id}/{act}")
    public String act(@PathVariable Long id, @PathVariable String act,
                      @RequestParam(required = false) String pickupCode,
                      HttpSession session, RedirectAttributes ra) {
        Long fid = factoryId(session);
        if (fid == null) return "redirect:/merchant/factory/login";

        ProcFactoryJob j = jobRepo.findByIdAndProcFactoryId(id, fid);
        if (j == null) {
            ra.addFlashAttribute("err", "这单不在你厂名下");
            return "redirect:/merchant/factory/jobs";
        }

        switch (act) {
            case "start" -> {
                if (!"PENDING".equals(j.getStatus())) return back(ra, j, "这单不是待加工状态");
                j.setStatus("DOING");
                j.setStartAt(LocalDateTime.now());
                back(ra, j, j.getJobNo() + " 已开工");
            }
            case "done" -> {
                if (!"DOING".equals(j.getStatus())) return back(ra, j, "先点开工再点完工");
                j.setStatus("DONE");
                j.setEndAt(LocalDateTime.now());
                if (j.getPickupCode() == null || j.getPickupCode().isEmpty()) {
                    j.setPickupCode(String.format("%04d", new Random().nextInt(10000)));
                }
                back(ra, j, j.getJobNo() + " 已完工，取件码 " + j.getPickupCode());
            }
            case "deliver" -> {
                if (!"DONE".equals(j.getStatus())) return back(ra, j, "还没完工，不能交件");
                String want = j.getPickupCode();
                String got = pickupCode == null ? "" : pickupCode.trim();
                if (want != null && !want.isEmpty() && !want.equalsIgnoreCase(got)) {
                    return back(ra, j, "取件码不对");
                }
                j.setStatus("DELIVERED");
                back(ra, j, j.getJobNo() + " 已交件");
            }
            case "cancel" -> {
                if ("DELIVERED".equals(j.getStatus())) return back(ra, j, "已交件的单不能作废");
                // 已结过账再作废，等于把当月账单的副数偷偷改小，账目就对不上了
                if (settled(fid, j)) return back(ra, j, "这单所在月份已经结过账，不能作废");
                j.setStatus("CANCELLED");
                back(ra, j, j.getJobNo() + " 已作废");
            }
            // 点错完工 / 点错交件是常事，留一条回头路，不用作废重录（重录会占掉一个单号）
            case "reopen" -> {
                if (!"DONE".equals(j.getStatus())) return back(ra, j, "只有已完工的单能撤销完工");
                if (settled(fid, j)) return back(ra, j, "这单所在月份已经结过账，不能撤销，先到对账页核对");
                j.setStatus("DOING");
                j.setEndAt(null);
                j.setPickupCode(null);
                back(ra, j, j.getJobNo() + " 已撤销完工，回到加工中");
            }
            case "undeliver" -> {
                if (!"DELIVERED".equals(j.getStatus())) return back(ra, j, "只有已交件的单能撤销交件");
                j.setStatus("DONE");
                back(ra, j, j.getJobNo() + " 已撤销交件，回到已完工");
            }
            default -> {
                return "redirect:/merchant/factory/jobs";
            }
        }
        j.setUpdatedAt(LocalDateTime.now());
        jobRepo.save(j);
        log.info("[外协单] {} factoryId={} jobNo={}", act, fid, j.getJobNo());
        return "redirect:/merchant/factory/jobs?tab=" + tabOf(j.getStatus());
    }

    private String back(RedirectAttributes ra, ProcFactoryJob j, String msg) {
        ra.addFlashAttribute("ok", msg);
        return "redirect:/merchant/factory/jobs?tab=" + tabOf(j.getStatus());
    }

    private String tabOf(String status) {
        return switch (status) {
            case "DOING" -> "DOING";
            case "DONE" -> "DONE";
            case "DELIVERED" -> "DELIVERED";
            default -> "PENDING";
        };
    }

    /** 这单完工所在月份，是否已经跟它那家店结过账 */
    private boolean settled(Long fid, ProcFactoryJob j) {
        if (j.getExtStoreId() == null || j.getEndAt() == null) return false;
        String m = java.time.YearMonth.from(j.getEndAt()).toString();
        return settleRepo.findByProcFactoryIdAndStoreTypeAndStoreIdAndSettleMonth(
                fid, "EXTERNAL", j.getExtStoreId(), m) != null;
    }

    // ==================== 拍照识别（OCR） ====================

    /** 上传一张照片，返回站内相对地址；识别接口再用绝对地址喂模型。 */
    @PostMapping("/ocr/upload")
    @ResponseBody
    public Map<String, Object> ocrUpload(@RequestParam("file") MultipartFile file, HttpSession session) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long fid = factoryId(session);
        if (fid == null) return fail(r, "登录已失效，请重新登录");
        if (file == null || file.isEmpty()) return fail(r, "没有收到图片");

        String ct = file.getContentType() == null ? "" : file.getContentType();
        if (!ct.startsWith("image/")) return fail(r, "只能拍照片（jpg/png）");
        if (file.getSize() > 20L * 1024 * 1024) return fail(r, "图片不能超过 20MB");

        try {
            String orig = file.getOriginalFilename();
            String ext = (orig != null && orig.contains("."))
                    ? orig.substring(orig.lastIndexOf('.')).toLowerCase() : ".jpg";
            if (ext.length() > 6) ext = ".jpg";
            String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String name = UUID.randomUUID().toString().replace("-", "") + ext;
            Path dir = Paths.get(aiUploadDir, "factory", date);
            Files.createDirectories(dir);
            file.transferTo(dir.resolve(name).toFile());

            String url = "/merchant/ai-files/factory/" + date + "/" + name;
            r.put("success", true);
            r.put("url", url);
            r.put("absUrl", publicBase + url);
            return r;
        } catch (Exception e) {
            log.error("[外协单] 上传失败 factoryId={}", fid, e);
            return fail(r, "上传失败：" + e.getMessage());
        }
    }

    /**
     * 识别一张加工单/验光单照片，返回结构化字段（不落库，交给前端回填表单）。
     *
     * <p>返回体里同时给 {@code raw}：模型说了什么原样带回，前端折叠显示。
     * 「识别不出」和「识别错了」是两种问题，前者要重拍，后者要人改，界面必须能区分。</p>
     */
    @PostMapping("/ocr/recognize")
    @ResponseBody
    public Map<String, Object> ocrRecognize(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long fid = factoryId(session);
        if (fid == null) return fail(r, "登录已失效，请重新登录");

        String url = body.get("imageUrl") == null ? "" : String.valueOf(body.get("imageUrl")).trim();
        if (url.isEmpty()) return fail(r, "没有图片地址");
        // 只接受本站 ai-files 下的图，避免被当成任意 URL 抓取代理
        if (!url.startsWith("/merchant/ai-files/") && !url.startsWith(publicBase)) {
            return fail(r, "图片地址不合法");
        }
        String abs = url.startsWith("http") ? url : publicBase + url;

        try {
            String raw = modelRouter.chatCompletionWithImagesNoQuota(SYS_PROMPT, "识别这张加工单", List.of(abs), 1500);
            Map<String, Object> fields = parseJson(raw);
            r.put("success", true);
            r.put("raw", raw);
            if (fields == null) {
                r.put("fields", null);
                r.put("message", "模型没返回结构化结果，请人工录入或重拍一张更清楚的");
            } else {
                r.put("fields", fields);
                r.put("message", "已识别，请核对后保存");
            }
            log.info("[外协单] OCR factoryId={} url={} parsed={}", fid, url, fields != null);
            return r;
        } catch (Exception e) {
            log.error("[外协单] OCR 失败 factoryId={}", fid, e);
            return fail(r, "识别失败：" + e.getMessage());
        }
    }

    private static final String SYS_PROMPT = String.join("\n",
            "你是眼镜加工厂的录单助手。用户会给你一张照片，可能是验光单、验光处置单、",
            "门店手写的加工单、镜片包装袋或镜腿标签。",
            "请把照片里的信息读出来，只输出一个 JSON 对象，不要 markdown 代码块，不要任何解释。",
            "格式：",
            "{\"customerName\":\"顾客姓名\",\"customerPhone\":\"手机号\",",
            " \"frame\":\"镜架，型号+颜色\",\"lens\":\"镜片，如 1.60 非球面 加硬\",\"qty\":1,",
            " \"right\":{\"sph\":-2.50,\"cyl\":-0.75,\"axis\":180,\"add\":null,\"pd\":31.5},",
            " \"left\":{\"sph\":-2.25,\"cyl\":-0.50,\"axis\":175,\"add\":null,\"pd\":32.0},",
            " \"note\":\"其他关键信息\"}",
            "规则：近视球镜为负、远视为正，柱镜同样带符号；轴位是 1-180 的整数；瞳距为毫米数。",
            "照片里没有或看不清的字段一律给 null，并在 note 里写明哪一项不清楚。绝对不要猜、不要凑。");

    /** 容忍模型偶尔用 ```json 包裹或前后带闲话。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJson(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        int a = t.indexOf('{');
        int b = t.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        t = t.substring(a, b + 1);
        try {
            return om.readValue(t, Map.class);
        } catch (Exception e) {
            log.warn("[外协单] 识别结果不是合法 JSON：{}", raw.length() > 300 ? raw.substring(0, 300) : raw);
            return null;
        }
    }

    // ==================== 工具 ====================

    private String nextJobNo(Long fid) {
        String day = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        LocalDateTime from = LocalDate.now().atStartOfDay();
        LocalDateTime to = from.plusDays(1);
        int seq = (int) jobRepo.countByProcFactoryIdAndCreatedAtBetween(fid, from, to) + 1;
        String no;
        do {
            no = "JF" + day + "-" + String.format("%03d", seq++);
        } while (jobRepo.findByProcFactoryIdAndJobNo(fid, no) != null && seq < 999);
        return no;
    }

    private Long factoryId(HttpSession session) {
        Object v = session.getAttribute("factoryId");
        return v instanceof Long ? (Long) v : null;
    }

    private String txt(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    private BigDecimal dec(String v) {
        String s = v == null ? "" : v.trim().replace("＋", "+").replace("－", "-").replace(",", "");
        if (s.isEmpty()) return null;
        try {
            BigDecimal d = new BigDecimal(s);
            if (d.abs().compareTo(new BigDecimal("99")) > 0) return null;   // 度数不可能超这个量级
            return d.setScale(2, RoundingMode.HALF_UP);
        } catch (Exception e) {
            return null;
        }
    }

    private Integer integer(String v) {
        String s = v == null ? "" : v.trim();
        if (s.isEmpty()) return null;
        try {
            return Integer.parseInt(s.replace(".0", ""));
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> fail(Map<String, Object> r, String msg) {
        r.put("success", false);
        r.put("message", msg);
        return r;
    }
}
