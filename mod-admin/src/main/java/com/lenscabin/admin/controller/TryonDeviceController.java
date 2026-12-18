package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.TryonStatsService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * AI试镜舱设备管理 Controller
 */
@Controller
@RequestMapping("/admin/store/tryon")
public class TryonDeviceController {

    private final TryonDeviceRepository deviceRepo;
    private final TryonRecordRepository recordRepo;
    private final UserRepository customerRepo;
    private final StoreRepository storeRepo;
    private final TryonStatsService statsService;

    public TryonDeviceController(TryonDeviceRepository deviceRepo,
                                  TryonRecordRepository recordRepo,
                                  UserRepository customerRepo,
                                  StoreRepository storeRepo,
                                  TryonStatsService statsService) {
        this.deviceRepo = deviceRepo;
        this.recordRepo = recordRepo;
        this.customerRepo = customerRepo;
        this.storeRepo = storeRepo;
        this.statsService = statsService;
    }

    @GetMapping
    public String list(Model model) {
        List<TryonDevice> devices = deviceRepo.findAll();
        model.addAttribute("devices", devices);
        model.addAttribute("stores", storeRepo.findAll());
        model.addAttribute("pageTitle", "试镜舱设备管理");
        // 列表页标准块指标：全量设备口径
        int onlineCount = (int) devices.stream().filter(d -> "ONLINE".equals(d.getStatus())).count();
        int errorCount = (int) devices.stream().filter(d -> "ERROR".equals(d.getStatus())).count();
        int totalTryon = devices.stream().mapToInt(TryonDevice::getTotalTryonCount).sum();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("设备总数", devices.size(), "accent"),
                ListStats.stat("在线", onlineCount, "ok"),
                ListStats.stat("异常", errorCount, "danger"),
                ListStats.stat("累计试戴", totalTryon)));
        return "admin/store/tryon-device-list";
    }

    @PostMapping("/register")
    public String register(@RequestParam Long storeId,
                           @RequestParam String deviceName,
                           @RequestParam(required = false) String model,
                           @RequestParam(required = false) String location,
                           RedirectAttributes ra) {
        TryonDevice d = new TryonDevice();
        d.setStoreId(storeId);
        d.setDeviceName(deviceName);
        d.setDeviceSn("TC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        d.setDeviceKey(UUID.randomUUID().toString().substring(0, 16));
        d.setModel(model);
        d.setLocation(location);
        d.setQrcode("https://lenscabin.com/tryon/scan?sn=" + d.getDeviceSn());
        deviceRepo.save(d);
        ra.addFlashAttribute("success", "设备已注册，SN: " + d.getDeviceSn());
        return "redirect:/admin/store/tryon";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        deviceRepo.deleteById(id);
        ra.addFlashAttribute("success", "设备已删除");
        return "redirect:/admin/store/tryon";
    }

    @GetMapping("/records")
    public String records(@RequestParam(required = false) Long storeId,
                          @RequestParam(required = false) String deviceSn,
                          Model model) {
        Long sid = storeId != null ? storeId : com.lenscabin.admin.config.SessionUtils.currentStoreIdOrDefault();
        List<TryonRecord> records;
        if (deviceSn != null && !deviceSn.isEmpty()) {
            records = recordRepo.findByDeviceSnOrderByCreatedAtDesc(deviceSn);
        } else {
            records = recordRepo.findByStoreIdOrderByCreatedAtDesc(sid);
        }
        Map<Long, String> customerNames = new java.util.HashMap<>();
        java.util.Set<Long> customerIds = new java.util.HashSet<>();
        java.util.Set<String> deviceSns = new java.util.HashSet<>();
        java.time.LocalDate today = java.time.LocalDate.now();
        int successCount = 0;
        int todayCount = 0;
        for (TryonRecord r : records) {
            Long cid = r.getCustomerId();
            if (cid != null) customerIds.add(cid);
            if (r.getDeviceSn() != null && !r.getDeviceSn().isBlank()) deviceSns.add(r.getDeviceSn());
            if (r.getResultImage() != null && !r.getResultImage().isEmpty()) successCount++;
            if (r.getCreatedAt() != null && r.getCreatedAt().toLocalDate().equals(today)) todayCount++;
            if (cid == null || customerNames.containsKey(cid)) continue;
            customerRepo.findById(cid).ifPresent(u -> {
                String n = u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName()
                        : (u.getNickname() != null && !u.getNickname().isBlank() ? u.getNickname() : u.getPhone());
                customerNames.put(cid, n != null && !n.isBlank() ? n : "客户 #" + cid);
            });
        }
        model.addAttribute("totalCount", records.size());
        model.addAttribute("todayCount", todayCount);
        model.addAttribute("successCount", successCount);
        model.addAttribute("successRate", records.isEmpty() ? 0 : Math.round(successCount * 100f / records.size()));
        model.addAttribute("customerCount", customerIds.size());
        model.addAttribute("deviceCount", deviceSns.size());
        model.addAttribute("records", records);
        model.addAttribute("customerNames", customerNames);
        model.addAttribute("stores", storeRepo.findAll());
        model.addAttribute("selectedStoreId", sid);
        model.addAttribute("pageTitle", "试戴记录");
        // 列表页标准块指标
        int rate = records.isEmpty() ? 0 : Math.round(successCount * 100f / records.size());
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("试戴记录", records.size(), "accent"),
                ListStats.stat("今日试戴", todayCount),
                ListStats.stat("成功试戴", successCount, "ok"),
                ListStats.stat("覆盖顾客", customerIds.size()),
                ListStats.stat("成功率", rate + "%", "ok")));
        return "admin/store/tryon-records";
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        Long storeId = com.lenscabin.admin.config.SessionUtils.currentStoreIdOrDefault();

        // 用统计服务获取聚合数据
        java.util.Map<String, Object> stats = statsService.getStoreStats(storeId);
        model.addAttribute("totalRecords", stats.get("totalRecords"));
        model.addAttribute("todayCount", stats.get("todayCount"));
        model.addAttribute("faceShapeCount", stats.get("faceShapeCount"));

        // 热门镜框 - 需要遍历记录
        List<TryonRecord> allRecords = recordRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        java.util.Map<String, Long> framePopularity = new java.util.LinkedHashMap<>();
        for (TryonRecord r : allRecords) {
            String fn = r.getFrameName() != null ? r.getFrameName() : "unknown";
            framePopularity.merge(fn, 1L, Long::sum);
        }
        java.util.Map<String, Long> sortedPopularity = framePopularity.entrySet().stream()
                .sorted(java.util.Map.Entry.<String, Long>comparingByValue().reversed())
                .collect(java.util.stream.Collectors.toMap(
                        java.util.Map.Entry::getKey, java.util.Map.Entry::getValue,
                        (a, b) -> a, java.util.LinkedHashMap::new));
        model.addAttribute("framePopularity", sortedPopularity);
        // 最热镜框 = 计数最高的镜框名（模板原写法 #maps.keySet 不存在 + 排序取首键逻辑也不对，改为控制器直算）
        String hottestFrame = sortedPopularity.entrySet().stream()
                .max(java.util.Map.Entry.comparingByValue())
                .map(java.util.Map.Entry::getKey)
                .orElse("-");
        model.addAttribute("hottestFrame", hottestFrame);
        model.addAttribute("pageTitle", "试戴数据看板");
        return "admin/store/tryon-dashboard";
    }

    @GetMapping("/detail/{id}")
    public String deviceDetail(@PathVariable Long id, Model model) {
        TryonDevice device = deviceRepo.findById(id).orElse(null);
        model.addAttribute("device", device);
        if (device != null) {
            List<TryonRecord> records = recordRepo
                    .findByDeviceSnOrderByCreatedAtDesc(device.getDeviceSn());
            model.addAttribute("records", records);
        }
        model.addAttribute("pageTitle", "设备详情");
        return "admin/store/tryon-device-detail";
    }
}