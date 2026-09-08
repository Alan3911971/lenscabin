package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.MerchantBomItemRepository;
import com.lenscabin.common.repository.MerchantCustomerRepository;
import com.lenscabin.common.repository.MerchantMaterialRepository;
import com.lenscabin.common.repository.MerchantWorkOrderProcessRepository;
import com.lenscabin.common.repository.MerchantWorkOrderRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.saas.service.ErpAiAgentService;
import com.lenscabin.saas.service.MerchantErpService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/merchant/erp")
public class MerchantErpController {

    private final MerchantErpService erpService;
    private final MerchantWorkOrderRepository woRepo;
    private final MerchantWorkOrderProcessRepository processRepo;
    private final MerchantMaterialRepository materialRepo;
    private final MerchantBomItemRepository bomRepo;
    private final MerchantCustomerRepository customerRepo;
    private final ErpAiAgentService aiAgent;

    public MerchantErpController(MerchantErpService erpService,
                                  MerchantWorkOrderRepository woRepo,
                                  MerchantWorkOrderProcessRepository processRepo,
                                  MerchantMaterialRepository materialRepo,
                                  MerchantBomItemRepository bomRepo,
                                  MerchantCustomerRepository customerRepo,
                                  ErpAiAgentService aiAgent) {
        this.erpService = erpService;
        this.woRepo = woRepo;
        this.processRepo = processRepo;
        this.materialRepo = materialRepo;
        this.bomRepo = bomRepo;
        this.customerRepo = customerRepo;
        this.aiAgent = aiAgent;
    }

    // ===== 物料库存 =====
    @GetMapping("/materials")
    public String materials(@RequestParam(required = false) String category, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("materials", erpService.getMaterials(fId, category));
        model.addAttribute("category", category);
        model.addAttribute("lowStockAlerts", erpService.getLowStockAlerts(fId));
        model.addAttribute("pageTitle", "物料库存");
        return "erp/materials";
    }

    @PostMapping("/materials/create")
    public String createMaterial(MerchantMaterial m, RedirectAttributes ra) {
        m.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.createMaterial(m);
        ra.addFlashAttribute("success", "物料创建成功");
        return "redirect:/merchant/erp/materials";
    }

    @GetMapping("/materials/{id}")
    public String materialDetail(@PathVariable Long id, Model model) {
        materialRepo.findById(id).ifPresent(m -> model.addAttribute("m", m));
        model.addAttribute("txs", erpService.getTransactions(MerchantSessionUtils.currentFactoryId(), id));
        model.addAttribute("pageTitle", "物料详情");
        return "erp/material-detail";
    }

    @PostMapping("/materials/update")
    public String updateMaterial(MerchantMaterial m, RedirectAttributes ra) {
        materialRepo.findById(m.getId()).ifPresent(existing -> {
            existing.setMaterialName(m.getMaterialName());
            existing.setCategory(m.getCategory());
            existing.setSpec(m.getSpec());
            existing.setUnit(m.getUnit());
            existing.setPurchasePrice(m.getPurchasePrice());
            existing.setMinStock(m.getMinStock());
            existing.setLocation(m.getLocation());
            existing.setBarcode(m.getBarcode());
            materialRepo.save(existing);
        });
        ra.addFlashAttribute("success", "物料已更新");
        return "redirect:/merchant/erp/materials/" + m.getId();
    }

    // @PostMapping("/materials/tx") -- removed: txList is a view operation, GET only

    @GetMapping("/materials/tx")
    public String txList(Long materialId, Model model) {
        model.addAttribute("txs", erpService.getTransactions(MerchantSessionUtils.currentFactoryId(), materialId));
        model.addAttribute("pageTitle", "物料流水");
        return "erp/material-tx";
    }

    // ===== BOM =====
    @GetMapping("/bom")
    public String bomList(Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("boms", erpService.getBoms(fId));
        model.addAttribute("materials", erpService.getMaterials(fId, null));
        model.addAttribute("pageTitle", "BOM管理");
        return "erp/bom";
    }

    @PostMapping("/bom/save")
    public String saveBom(MerchantBomItem bom, RedirectAttributes ra) {
        bom.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.saveBom(bom);
        ra.addFlashAttribute("success", "BOM保存成功");
        return "redirect:/merchant/erp/bom";
    }

    // ===== 工单 =====
    @GetMapping("/work-orders")
    public String workOrders(String status, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("orders", erpService.getWorkOrders(fId, status));
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "工单管理");
        return "erp/work-orders";
    }

    @GetMapping("/work-orders/create")
    public String createWoForm(Model model) {
        model.addAttribute("boms", erpService.getBoms(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "新建工单");
        return "erp/work-order-form";
    }

    @PostMapping("/work-orders/create")
    public String createWo(MerchantWorkOrder wo, RedirectAttributes ra) {
        wo.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.createWorkOrder(wo);
        ra.addFlashAttribute("success", "工单创建成功");
        return "redirect:/merchant/erp/work-orders";
    }

    @GetMapping("/work-orders/{id}")
    public String woDetail(@PathVariable Long id, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("order", woRepo.findById(id).orElse(null));
        model.addAttribute("processes", erpService.getProcesses(id));
        model.addAttribute("inspections", erpService.getInspections(fId, id));
        model.addAttribute("pageTitle", "工单详情");
        return "erp/work-order-detail";
    }

    @PostMapping("/work-orders/process/report")
    public String reportProcess(Long processId, int qty, String worker, RedirectAttributes ra) {
        MerchantWorkOrderProcess p = erpService.reportProcess(processId, qty, worker);
        if (p != null) {
            ra.addFlashAttribute("success", "工序报工成功");
            return "redirect:/merchant/erp/work-orders/" + p.getWorkOrderId();
        }
        ra.addFlashAttribute("error", "报工失败");
        return "redirect:/merchant/erp/work-orders";
    }

    // ===== 质检 =====
    @GetMapping("/qc")
    public String qcList(Long workOrderId, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("inspections", erpService.getInspections(fId, workOrderId));
        model.addAttribute("orders", erpService.getWorkOrders(fId, null));
        model.addAttribute("pageTitle", "品质管控");
        return "erp/qc";
    }

    @PostMapping("/qc/create")
    public String createQc(MerchantQualityInspection qc, RedirectAttributes ra) {
        qc.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.createInspection(qc);
        ra.addFlashAttribute("success", "质检记录已保存");
        return "redirect:/merchant/erp/qc?workOrderId=" + qc.getWorkOrderId();
    }

    // ===== 计件工资 =====
    @GetMapping("/wages")
    public String wages(String month, Model model) {
        model.addAttribute("wages", erpService.getWages(MerchantSessionUtils.currentFactoryId(), month));
        model.addAttribute("pageTitle", "计件工资");
        return "erp/wages";
    }

    @PostMapping("/wages/calculate")
    public String calcWages(String month, RedirectAttributes ra) {
        var wages = erpService.calculateMonthlyWages(MerchantSessionUtils.currentFactoryId(), month);
        ra.addFlashAttribute("success", "已计算 " + month + " 月工资, 共 " + wages.size() + " 条");
        return "redirect:/merchant/erp/wages?month=" + month;
    }

    // ===== 客户详情 =====
    @GetMapping("/customers/{id}")
    public String customerDetail(@PathVariable Long id, Model model) {
        customerRepo.findById(id).ifPresent(c -> model.addAttribute("c", c));
        model.addAttribute("orders", erpService.getSalesOrders(MerchantSessionUtils.currentFactoryId(), null));
        model.addAttribute("pageTitle", "客户详情");
        return "erp/customer-detail";
    }

    @PostMapping("/customers/update")
    public String updateCustomer(MerchantCustomer c, RedirectAttributes ra) {
        erpService.getCustomers(MerchantSessionUtils.currentFactoryId()).stream()
                .filter(cu -> cu.getId().equals(c.getId())).findFirst().ifPresent(existing -> {
                    existing.setCustomerName(c.getCustomerName());
                    existing.setContactPerson(c.getContactPerson());
                    existing.setPhone(c.getPhone());
                    existing.setSettlementPeriod(c.getSettlementPeriod());
                    existing.setAddress(c.getAddress());
                    existing.setRemark(c.getRemark());
                    erpService.saveCustomer(existing);
                });
        ra.addFlashAttribute("success", "客户已更新");
        return "redirect:/merchant/erp/customers/" + c.getId();
    }

    // ===== BOM编辑/删除 =====
    @PostMapping("/bom/delete/{id}")
    public String deleteBom(@PathVariable Long id, RedirectAttributes ra) {
        bomRepo.deleteById(id);
        ra.addFlashAttribute("success", "BOM已删除");
        return "redirect:/merchant/erp/bom";
    }

    // ===== 看板 =====
    @GetMapping("/kanban")
    public String kanban(Model model) {
        model.addAttribute("kanban", erpService.getWorkshopKanban(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "车间看板");
        return "erp/kanban";
    }

    // ===== 财务 =====
    @GetMapping("/finance")
    public String finance(Model model) {
        model.addAttribute("summary", erpService.getFinanceSummary(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "财务核算");
        return "erp/finance";
    }

    // ===== 销售订单 =====
    @GetMapping("/orders")
    public String salesOrders(String status, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("orders", erpService.getSalesOrders(fId, status));
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "销售订单");
        return "erp/orders";
    }

    @PostMapping("/orders/create")
    public String createSalesOrder(MerchantSalesOrder so, RedirectAttributes ra) {
        so.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.createSalesOrder(so);
        ra.addFlashAttribute("success", "订单创建成功，等待报价");
        return "redirect:/merchant/erp/orders";
    }

    @PostMapping("/orders/review")
    public String reviewOrder(Long orderId, Boolean approved, String reviewComment, RedirectAttributes ra) {
        String reviewer = "管理员";
        erpService.reviewOrder(orderId, approved != null && approved, reviewer, reviewComment);
        ra.addFlashAttribute("success", "订单审核完成");
        return "redirect:/merchant/erp/orders";
    }

    @PostMapping("/orders/ship")
    public String shipOrder(Long orderId, int qty, RedirectAttributes ra) {
        erpService.shipOrder(orderId, qty);
        ra.addFlashAttribute("success", "发货成功");
        return "redirect:/merchant/erp/orders";
    }

    // ===== 批次追溯 =====
    @GetMapping("/trace")
    public String trace(@RequestParam(required = false) String batchNo, Model model) {
        if (batchNo != null && !batchNo.isBlank()) {
            model.addAttribute("trace", erpService.traceByBatch(batchNo));
        }
        model.addAttribute("batchNos", erpService.getBatchNos(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("batchNo", batchNo);
        model.addAttribute("pageTitle", "批次追溯");
        return "erp/trace";
    }

    // ===== 呆滞物料 =====
    @GetMapping("/stagnant")
    public String stagnant(@RequestParam(defaultValue = "30") int days, Model model) {
        model.addAttribute("items", erpService.getStagnantMaterials(MerchantSessionUtils.currentFactoryId(), days));
        model.addAttribute("days", days);
        model.addAttribute("pageTitle", "呆滞物料");
        return "erp/stagnant";
    }

    // ===== 外协管理 =====
    @GetMapping("/outsource")
    public String outsourceList(Model model) {
        model.addAttribute("processes", erpService.getOutsourceProcesses(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("orders", erpService.getWorkOrders(MerchantSessionUtils.currentFactoryId(), null));
        model.addAttribute("processableProcesses", erpService.getProcessableProcesses(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "外协管理");
        return "erp/outsource";
    }

    @PostMapping("/outsource/set")
    public String setOutsource(Long processId, String outsourcedTo, java.math.BigDecimal cost, RedirectAttributes ra) {
        erpService.setOutsource(processId, outsourcedTo, cost);
        ra.addFlashAttribute("success", "已设为外协");
        return "redirect:/merchant/erp/outsource";
    }

    @PostMapping("/outsource/complete")
    public String completeOutsource(Long processId, int qty, RedirectAttributes ra) {
        erpService.completeOutsource(processId, qty);
        ra.addFlashAttribute("success", "外协完工回厂");
        return "redirect:/merchant/erp/outsource";
    }

    // ===== 客户档案 =====
    @GetMapping("/customers")
    public String customers(Model model) {
        model.addAttribute("customers", erpService.getCustomers(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "客户档案");
        return "erp/customers";
    }

    @PostMapping("/customers/save")
    public String saveCustomer(MerchantCustomer c, RedirectAttributes ra) {
        c.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.saveCustomer(c);
        ra.addFlashAttribute("success", "客户保存成功");
        return "redirect:/merchant/erp/customers";
    }

    // ===== 返修单 =====
    @PostMapping("/repair/create")
    public String createRepair(Long factoryId, String customerName, String productName,
                               int qty, String defectDesc, Long originalOrderId, RedirectAttributes ra) {
        var so = erpService.createRepairOrder(
                MerchantSessionUtils.currentFactoryId(), customerName, productName, qty, defectDesc, originalOrderId);
        ra.addFlashAttribute("success", "返修单已创建，工单号: " + so.getWorkOrderNo());
        return "redirect:/merchant/erp/orders?status=IN_PRODUCTION";
    }

    // ===== 月度盘点 =====
    @GetMapping("/stocktake")
    public String stocktake(Model model) {
        model.addAttribute("items", erpService.prepareStocktake(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "月度盘点");
        return "erp/stocktake";
    }

    @PostMapping("/stocktake/submit")
    public String submitStocktake(@RequestParam String stocktakeJson, RedirectAttributes ra) {
        // Parse simple format: materialId:actualQty,...
        int count = 0;
        for (String pair : stocktakeJson.split(",")) {
            String[] parts = pair.split(":");
            if (parts.length == 2) {
                try {
                    Long mid = Long.parseLong(parts[0]);
                    int qty = Integer.parseInt(parts[1]);
                    int currentStock = materialRepo.findById(mid).map(m -> m.getCurrentStock()).orElse(0);
                    erpService.recordTransaction(MerchantSessionUtils.currentFactoryId(), mid,
                            "STOCKTAKE", qty - currentStock, "盘点", "管理员", "月度盘点");
                    count++;
                } catch (Exception ignored) {}
            }
        }
        ra.addFlashAttribute("success", "盘点完成，已更新 " + count + " 项");
        return "redirect:/merchant/erp/stocktake";
    }

    // ===== 数据分析报表 =====
    @GetMapping("/analytics")
    public String analytics(Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("trend", erpService.getMonthlyProductionTrend(fId));
        model.addAttribute("defect", erpService.getDefectStats(fId));
        model.addAttribute("inventoryValue", erpService.getInventoryValue(fId));
        model.addAttribute("pageTitle", "数据分析");
        return "erp/analytics";
    }

    @GetMapping("/analytics/export")
    @ResponseBody
    public String exportCsv() {
        return erpService.exportProductionCsv(MerchantSessionUtils.currentFactoryId());
    }

    // ===== 打印 =====
    @GetMapping("/print/{orderId}")
    @ResponseBody
    public String printOrder(@PathVariable Long orderId) {
        var data = erpService.getOrderPrintData(orderId);
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='UTF-8'>");
        html.append("<style>body{font-family:sans-serif;padding:20px}table{width:100%;border-collapse:collapse}td,th{border:1px solid #333;padding:8px}.title{text-align:center;font-size:20px;font-weight:bold;margin-bottom:20px}</style>");
        html.append("</head><body>");
        html.append("<div class='title'>销售订单 - ").append(data.getOrDefault("orderNo", "")).append("</div>");
        html.append("<table>");
        for (var e : data.entrySet()) {
            html.append("<tr><td style='font-weight:bold;width:120px'>").append(e.getKey()).append("</td><td>").append(e.getValue()).append("</td></tr>");
        }
        html.append("</table></body></html>");
        return html.toString();
    }

    // ===== AI 智能分析 =====
    @GetMapping("/agent")
    public String aiAgent(Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("schedule", aiAgent.suggestSchedule(fId));
        model.addAttribute("quality", aiAgent.analyzeQuality(fId));
        model.addAttribute("replenish", aiAgent.suggestReplenishment(fId));
        model.addAttribute("summary", aiAgent.generateProductionSummary(fId));
        model.addAttribute("pageTitle", "AI智能分析");
        return "erp/agent";
    }

    @GetMapping("/agent/price-suggest")
    @ResponseBody
    public Map<String, Object> priceSuggest(String productName) {
        return aiAgent.suggestPrice(MerchantSessionUtils.currentFactoryId(), productName);
    }

    // ===== 智能库存助手（对话式） =====
    @PostMapping("/agent/inventory-chat")
    @ResponseBody
    public Map<String, Object> inventoryChat(@RequestBody Map<String, Object> body,
                                              jakarta.servlet.http.HttpSession httpSession) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        String message = (String) body.getOrDefault("message", "");
        @SuppressWarnings("unchecked")
        Map<String, Object> session = (Map<String, Object>) httpSession.getAttribute("inventoryChat");
        if (session == null) {
            session = new java.util.LinkedHashMap<>();
        }
        Map<String, Object> result = aiAgent.processInventoryChat(fId, message, session);
        httpSession.setAttribute("inventoryChat", session);

        // 用户确认 https://www.readclub.com
        if ("确认".equals(message.trim()) && Boolean.TRUE.equals(result.get("ready"))) {
            String op = (String) session.get("operation");
            Long matId = (Long) session.get("materialId");
            int qty = (int) session.get("qty");
            try {
                if (matId != null && matId > 0) {
                    erpService.recordTransaction(fId, matId, op, qty, null, "AI助手", "AI智能" + op);
                } else if (matId != null && matId == -1L && "STOCKTAKE".equals(op)) {
                    for (MerchantMaterial m : erpService.getMaterials(fId, null)) {
                        erpService.recordTransaction(fId, m.getId(), "STOCKTAKE", 0, "AI盘点", "AI助手", "AI智能盘点");
                    }
                }
                result.put("reply", "✅ 操作已完成！" + (matId != null && matId > 0 ?
                        "物料已" + ("INBOUND".equals(op) ? "入库" : "出库") : "盘点已记录"));
                result.put("done", true);
                httpSession.removeAttribute("inventoryChat");
            } catch (Exception e) {
                result.put("reply", "❌ 操作失败: " + e.getMessage());
            }
        }
        return result;
    }

    // ===== 库存操作单据审核 =====
    @GetMapping("/inv-ops")
    public String inventoryOps(@RequestParam(defaultValue = "PENDING") String status, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("ops", erpService.getPendingOps(fId, status));
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "库存单据审核");
        return "erp/inv-ops";
    }

    @PostMapping("/inv-ops/approve/{id}")
    public String approveOp(@PathVariable Long id, String remark, RedirectAttributes ra) {
        erpService.approveOp(id, "管理员", remark);
        ra.addFlashAttribute("success", "单据已审核通过，库存已更新");
        return "redirect:/merchant/erp/inv-ops";
    }

    @PostMapping("/inv-ops/reject/{id}")
    public String rejectOp(@PathVariable Long id, String remark, RedirectAttributes ra) {
        erpService.rejectOp(id, "管理员", remark);
        ra.addFlashAttribute("success", "单据已驳回");
        return "redirect:/merchant/erp/inv-ops";
    }

    // ===== 文件上传 =====
    @PostMapping("/upload")
    @ResponseBody
    public Map<String, Object> uploadFile(@RequestParam("file") org.springframework.web.multipart.MultipartFile file) {
        Map<String, Object> r = new java.util.LinkedHashMap<>();
        if (file.isEmpty()) { r.put("success", false); r.put("message", "文件为空"); return r; }
        try {
            String dateDir = java.time.LocalDate.now().toString().replace("-", "");
            String ext = "";
            String origName = file.getOriginalFilename();
            if (origName != null && origName.contains(".")) ext = origName.substring(origName.lastIndexOf("."));
            String filename = java.util.UUID.randomUUID().toString().substring(0, 12) + ext;
            java.nio.file.Path saveDir = java.nio.file.Paths.get("/data/lenscabin/uploads", dateDir);
            java.nio.file.Files.createDirectories(saveDir);
            java.nio.file.Path target = saveDir.resolve(filename);
            file.transferTo(target.toFile());
            String url = "/uploads/" + dateDir + "/" + filename;
            r.put("success", true); r.put("url", url); r.put("message", "上传成功");
        } catch (Exception e) {
            r.put("success", false); r.put("message", "上传失败: " + e.getMessage());
        }
        return r;
    }
}
