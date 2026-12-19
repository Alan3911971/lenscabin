package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/store/appointment")
public class StoreAppointmentController {

    private final StoreAppointmentRepository repo;
    private final StoreMemberRepository memberRepo;

    public StoreAppointmentController(StoreAppointmentRepository repo,
                                       StoreMemberRepository memberRepo) {
        this.repo = repo;
        this.memberRepo = memberRepo;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String type,
                       @RequestParam(required = false) String date,
                       @RequestParam(required = false) String status,
                       Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<StoreAppointment> allData = repo.findByStoreIdOrderByCreatedAtDesc(storeId);
        List<StoreAppointment> all = allData;

        // 指标卡：口径为全量数据（筛选之前）
        long statPending = allData.stream().filter(a -> "PENDING".equals(a.getStatus())).count();
        long statConfirmed = allData.stream().filter(a -> "CONFIRMED".equals(a.getStatus())).count();
        long statCompleted = allData.stream().filter(a -> "COMPLETED".equals(a.getStatus())).count();
        String statToday = LocalDate.now().toString();
        long statTodayCount = allData.stream().filter(a -> a.getAppointmentTime() != null
            && a.getAppointmentTime().toLocalDate().toString().equals(statToday)).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("预约总数", allData.size()),
                ListStats.stat("待确认", statPending, "warn"),
                ListStats.stat("已确认", statConfirmed, "accent"),
                ListStats.stat("已完成", statCompleted, "ok"),
                ListStats.stat("今日预约", statTodayCount)
        ));

        // 按类型筛选
        if (type != null && !type.isEmpty()) {
            all = all.stream().filter(a -> type.equals(a.getAppointmentType())).collect(Collectors.toList());
        }
        // 按日期筛选
        if (date != null && !date.isEmpty()) {
            all = all.stream().filter(a -> a.getAppointmentTime() != null
                && a.getAppointmentTime().toLocalDate().toString().equals(date)).collect(Collectors.toList());
        }
        // 按状态筛选
        if (status != null && !status.isEmpty()) {
            all = all.stream().filter(a -> status.equals(a.getStatus())).collect(Collectors.toList());
        }

        // 今日预约
        String today = LocalDate.now().toString();
        long todayCount = all.stream().filter(a -> a.getAppointmentTime() != null
            && a.getAppointmentTime().toLocalDate().toString().equals(today)).count();

        // 各类型数量
        Map<String, Long> typeCount = new LinkedHashMap<>();
        for (StoreAppointment a : all) {
            String t = a.getAppointmentType() != null ? a.getAppointmentType() : "OTHER";
            typeCount.merge(t, 1L, Long::sum);
        }

        model.addAttribute("appointments", all);
        model.addAttribute("type", type);
        model.addAttribute("date", date);
        model.addAttribute("selStatus", status);
        model.addAttribute("todayCount", todayCount);
        model.addAttribute("typeCount", typeCount);
        model.addAttribute("totalCount", all.size());
        model.addAttribute("pageTitle", "预约管理");
        return "admin/store/appointment-list";
    }

    @PostMapping("/create")
    public String create(@RequestParam String appointmentType,
                         @RequestParam(required = false) Long memberId,
                         @RequestParam String memberName,
                         @RequestParam String memberPhone,
                         @RequestParam String appointmentTime,
                         @RequestParam(required = false) String remark,
                         RedirectAttributes ra) {
        StoreAppointment a = new StoreAppointment();
        a.setStoreId(SessionUtils.currentStoreId());
        a.setAppointmentType(appointmentType);
        a.setMemberId(memberId);
        a.setMemberName(memberName);
        a.setMemberPhone(memberPhone);
        a.setAppointmentTime(LocalDateTime.parse(appointmentTime));
        a.setRemark(remark);
        repo.save(a);
        ra.addFlashAttribute("success", "预约已创建");
        return "redirect:/admin/store/appointment";
    }

    @PostMapping("/status/{id}")
    public String updateStatus(@PathVariable Long id, @RequestParam String status,
                               @RequestParam(required = false) String canceledReason,
                               RedirectAttributes ra) {
        StoreAppointment a = repo.findById(id).orElse(null);
        if (a != null) {
            a.setStatus(status);
            if ("CANCELLED".equals(status) && canceledReason != null) {
                a.setCanceledReason(canceledReason);
            }
            repo.save(a);
        }
        ra.addFlashAttribute("success", "状态已更新");
        return "redirect:/admin/store/appointment";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        repo.deleteById(id);
        ra.addFlashAttribute("success", "预约已删除");
        return "redirect:/admin/store/appointment";
    }
}
