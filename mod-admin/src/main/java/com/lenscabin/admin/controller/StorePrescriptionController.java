package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Prescription;
import com.lenscabin.common.repository.PrescriptionRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/store/prescription")
public class StorePrescriptionController {

    private final PrescriptionRepository repo;

    public StorePrescriptionController(PrescriptionRepository repo) {
        this.repo = repo;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String keyword, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<Prescription> allData = repo.findByStoreIdOrderByCreatedAtDesc(storeId);
        List<Prescription> all = allData;
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.toLowerCase();
            all = all.stream()
                .filter(p -> (p.getMemberName() != null && p.getMemberName().toLowerCase().contains(kw))
                    || (p.getMemberPhone() != null && p.getMemberPhone().contains(kw)))
                .collect(Collectors.toList());
        }
        model.addAttribute("prescriptions", all);
        model.addAttribute("keyword", keyword);

        // 指标卡口径：全量数据（不受关键字搜索影响）
        int single = 0, progressive = 0, dml = 0;
        for (Prescription p : allData) {
            String t = p.getPrescType();
            if ("SINGLE".equals(t)) single++;
            else if ("PROGRESSIVE".equals(t)) progressive++;
            else if ("DML".equals(t)) dml++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("验光单总数", allData.size()),
                ListStats.stat("单光", single),
                ListStats.stat("渐进", progressive, "accent"),
                ListStats.stat("离焦", dml, "ok")
        ));
        model.addAttribute("pageTitle", "验光处置单");
        return "admin/store/prescription/list";
    }

    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("prescription", new Prescription());
        model.addAttribute("pageTitle", "新建验光处置单");
        return "admin/store/prescription/form";
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model) {
        Prescription p = repo.findById(id).orElse(null);
        if (p == null || !p.getStoreId().equals(SessionUtils.currentStoreId())) {
            return "redirect:/admin/store/prescription";
        }
        model.addAttribute("prescription", p);
        model.addAttribute("pageTitle", "编辑验光处置单");
        return "admin/store/prescription/form";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String memberName,
                       @RequestParam(required = false) String memberPhone,
                       @RequestParam(required = false) BigDecimal sphRight,
                       @RequestParam(required = false) BigDecimal sphLeft,
                       @RequestParam(required = false) BigDecimal cylRight,
                       @RequestParam(required = false) BigDecimal cylLeft,
                       @RequestParam(required = false) Integer axisRight,
                       @RequestParam(required = false) Integer axisLeft,
                       @RequestParam(required = false) Integer pdRight,
                       @RequestParam(required = false) Integer pdLeft,
                       @RequestParam(required = false) Integer pdTotal,
                       @RequestParam(required = false) Integer phRight,
                       @RequestParam(required = false) Integer phLeft,
                       @RequestParam(required = false) BigDecimal addRight,
                       @RequestParam(required = false) BigDecimal addLeft,
                       @RequestParam(required = false) BigDecimal vaRight,
                       @RequestParam(required = false) BigDecimal vaLeft,
                       @RequestParam(required = false) String notes,
                       @RequestParam(required = false) String prescType,
                       RedirectAttributes ra) {
        Prescription p = (id != null && id > 0) ? repo.findById(id).orElse(new Prescription()) : new Prescription();
        if (id == null || id == 0) {
            p.setStoreId(SessionUtils.currentStoreId());
            p.setCreatedAt(LocalDateTime.now());
        }
        // 防越权: 编辑时校验归属当前门店
        if (p.getId() != null && !p.getStoreId().equals(SessionUtils.currentStoreId())) {
            ra.addFlashAttribute("error", "无权操作其他门店的验光处置单");
            return "redirect:/admin/store/prescription";
        }
        if (axisRight != null && (axisRight < 0 || axisRight > 180)) axisRight = null;
        if (axisLeft != null && (axisLeft < 0 || axisLeft > 180)) axisLeft = null;
        p.setMemberName(memberName);
        p.setMemberPhone(memberPhone);
        p.setSphRight(sphRight); p.setSphLeft(sphLeft);
        p.setCylRight(cylRight); p.setCylLeft(cylLeft);
        p.setAxisRight(axisRight); p.setAxisLeft(axisLeft);
        p.setPdRight(pdRight); p.setPdLeft(pdLeft);
        p.setPdTotal(pdTotal);
        p.setPhRight(phRight); p.setPhLeft(phLeft);
        p.setAddRight(addRight); p.setAddLeft(addLeft);
        p.setVaRight(vaRight); p.setVaLeft(vaLeft);
        p.setPrescType(prescType != null ? prescType : "SINGLE");
        p.setNotes(notes);
        p.setStaffName("管理员");
        p.setUpdatedAt(LocalDateTime.now());
        repo.save(p);
        ra.addFlashAttribute("success", "验光处置单已保存");
        return "redirect:/admin/store/prescription";
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Prescription p = repo.findById(id).orElse(null);
        if (p == null || !p.getStoreId().equals(SessionUtils.currentStoreId())) {
            return "redirect:/admin/store/prescription";
        }
        model.addAttribute("prescription", p);
        return "admin/store/prescription/detail";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        Prescription p = repo.findById(id).orElse(null);
        if (p != null && p.getStoreId().equals(SessionUtils.currentStoreId())) {
            repo.deleteById(id);
            ra.addFlashAttribute("success", "验光处置单已删除");
        } else {
            ra.addFlashAttribute("error", "验光处置单不存在或无权删除");
        }
        return "redirect:/admin/store/prescription";
    }
}
