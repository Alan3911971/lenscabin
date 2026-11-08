package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FissionMember;
import com.lenscabin.common.entity.FissionPlan;
import com.lenscabin.common.entity.FissionWithdraw;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.FissionMemberRepository;
import com.lenscabin.common.repository.FissionPlanRepository;
import com.lenscabin.common.repository.FissionWithdrawRepository;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.saas.service.FissionService;
import com.lenscabin.saas.service.WechatTransferService;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 店员端 App · 297 裂变提现（2026-10-18 新建）
 *
 * <p>用户口径：「297 活动后台处理提现」要在 App 里能操作，且<b>店长可直接打款</b>。
 *
 * <p>为什么不用现有的 {@code approveWithdraw}：
 * 它只把状态改成 PAID，<b>并不真的打钱</b>；真打款在 {@link WechatTransferService}
 * 走微信商家转账（用户确认收款模式），结果由 {@code handleTransferNotify} 按
 * {@code out_bill_no} 幂等回写。这里做的是<b>真正发起转账</b>。
 *
 * <p>三条铁律：
 * <ul>
 *   <li><b>先全量校验、再统一赋值</b> —— {@code @Transactional} 里 {@code return} 是正常提交，
 *       「先改实体再校验」会半落库（余额扣了状态没改）</li>
 *   <li><b>转账受理 ≠ 打款成功</b>：受理后状态是 {@code PROCESSING/WAIT_USER_CONFIRM}，
 *       必须<b>如实告诉店长「已提交，等对方确认收款」</b>，不能显示「打款成功」</li>
 *   <li><b>驳回必须退余额</b>，复用 {@link FissionService#rejectWithdraw}，
 *       不自己写一套（两套算法必然漂移）</li>
 * </ul>
 */
@RestController
@RequestMapping("/merchant/api/app/fission")
public class MerchantFissionAppApiController {

    private final FissionWithdrawRepository withdrawRepo;
    private final FissionMemberRepository memberRepo;
    private final FissionPlanRepository planRepo;
    private final UserRepository userRepo;
    private final FissionService fissionService;
    private final WechatTransferService transferService;

    public MerchantFissionAppApiController(FissionWithdrawRepository withdrawRepo,
                                           FissionMemberRepository memberRepo,
                                           FissionPlanRepository planRepo,
                                           UserRepository userRepo,
                                           FissionService fissionService,
                                           WechatTransferService transferService) {
        this.withdrawRepo = withdrawRepo;
        this.memberRepo = memberRepo;
        this.planRepo = planRepo;
        this.userRepo = userRepo;
        this.fissionService = fissionService;
        this.transferService = transferService;
    }

    // ============================================================
    // 1) 本店提现列表
    // ============================================================
    @GetMapping("/withdraws")
    public Map<String, Object> list(@RequestParam(required = false) String status) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) { r.put("success", false); r.put("message", "登录态缺失门店"); return r; }
            // 只看本店的提现 —— 跨店能看到别人的钱是严重问题
            List<FissionWithdraw> all = withdrawRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<Map<String, Object>> list = new ArrayList<>();
            int pending = 0;
            BigDecimal pendingAmt = BigDecimal.ZERO;
            for (FissionWithdraw w : all) {
                if (status != null && !status.isEmpty() && !"ALL".equalsIgnoreCase(status)
                        && !status.equals(w.getStatus())) continue;
                if ("PENDING".equals(w.getStatus())) {
                    pending++;
                    if (w.getAmount() != null) pendingAmt = pendingAmt.add(w.getAmount());
                }
                list.add(brief(w));
            }
            r.put("list", list);
            r.put("total", list.size());
            r.put("pendingCount", pending);
            r.put("pendingAmount", pendingAmt);
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "读提现列表失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 2) 提现详情（含套餐、会员、可打款性判断）
    // ============================================================
    @GetMapping("/withdraws/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            FissionWithdraw w = withdrawRepo.findById(id).orElse(null);
            if (w == null) { r.put("success", false); r.put("message", "提现记录不存在"); return r; }
            if (storeId != null && !storeId.equals(w.getStoreId())) {
                r.put("success", false);
                r.put("message", "这条提现不属于本店，不能查看");
                return r;
            }
            r.putAll(brief(w));

            FissionPlan plan = planRepo.findById(w.getPlanId()).orElse(null);
            r.put("planTitle", plan == null ? null : plan.getTitle());
            r.put("planPrice", plan == null ? null : plan.getPrice());
            r.put("level1Rate", plan == null ? null : plan.getLevel1Rate());
            r.put("level2Rate", plan == null ? null : plan.getLevel2Rate());

            FissionMember m = memberRepo.findByUserIdAndPlanId(w.getUserId(), w.getPlanId()).orElse(null);
            r.put("memberBalance", m == null ? null : m.getBalance());
            r.put("memberTotalEarned", m == null ? null : m.getTotalEarned());
            r.put("directCount", m == null ? null : m.getDirectCount());
            r.put("teamCount", m == null ? null : m.getTeamCount());

            // 能不能打款：收款人 openid 必须有，否则微信会直接拒
            User u = userRepo.findById(w.getUserId()).orElse(null);
            String openid = null;
            if (u != null) {
                openid = (u.getMiniOpenid() != null && !u.getMiniOpenid().isEmpty())
                        ? u.getMiniOpenid() : u.getOpenid();
            }
            r.put("hasOpenid", openid != null && !openid.isEmpty());
            r.put("payable", "PENDING".equals(w.getStatus()) && openid != null && !openid.isEmpty());
            if (openid == null || openid.isEmpty()) {
                r.put("blockReason", "该用户没有小程序 openid，无法发起商家转账（让顾客重新授权登录）");
            }
            // 微信要求：转账金额 ≥ 2000 元时必须传收款人真实姓名
            BigDecimal amt = w.getAmount();
            r.put("needRealName", amt != null && amt.compareTo(new BigDecimal("2000")) >= 0);
            if (amt != null && amt.compareTo(new BigDecimal("2000")) >= 0
                    && (w.getRealName() == null || w.getRealName().trim().isEmpty())) {
                r.put("blockReason", "金额 ≥ 2000 元，微信要求收款人真实姓名，这单没填");
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "读提现详情失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 3) 打款（真调微信商家转账）
    // ============================================================
    @PostMapping("/withdraws/{id}/pay")
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    public Map<String, Object> pay(@PathVariable Long id,
                                  @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            FissionWithdraw w = withdrawRepo.findById(id).orElse(null);
            if (w == null) { r.put("success", false); r.put("message", "提现记录不存在"); return r; }

            // ---- 第一步：全量校验，一个字段都不碰 ----
            List<String> miss = new ArrayList<>();
            if (storeId != null && !storeId.equals(w.getStoreId())) miss.add("这条提现不属于本店");
            if (!"PENDING".equals(w.getStatus())) {
                miss.add("状态是 " + w.getStatus() + "，不是待打款");
            }
            if (w.getAmount() == null || w.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                miss.add("金额无效");
            }
            User u = userRepo.findById(w.getUserId()).orElse(null);
            String openid = null;
            if (u != null) {
                openid = (u.getMiniOpenid() != null && !u.getMiniOpenid().isEmpty())
                        ? u.getMiniOpenid() : u.getOpenid();
            }
            if (openid == null || openid.isEmpty()) miss.add("该用户没有小程序 openid，无法转账");
            // 微信硬性要求：≥2000 元必须传真实姓名
            String realName = w.getRealName();
            if (body != null && body.get("realName") != null
                    && !String.valueOf(body.get("realName")).trim().isEmpty()) {
                realName = String.valueOf(body.get("realName")).trim();
            }
            if (w.getAmount() != null && w.getAmount().compareTo(new BigDecimal("2000")) >= 0
                    && (realName == null || realName.trim().isEmpty())) {
                miss.add("金额 ≥ 2000 元，微信要求收款人真实姓名");
            }
            if (!miss.isEmpty()) {
                r.put("success", false);
                r.put("message", "不能打款：" + String.join(" · ", miss));
                return r;
            }

            // ---- 第二步：调微信（外部调用，不能放在事务里）----
            String outBillNo = "FW" + w.getStoreId() + w.getUserId() + w.getId();
            // 金额转分：用 movePointRight(2) 避免 double 精度丢钱（0.01 元级别必须精确）
            int cents = w.getAmount().movePointRight(2).intValue();
            WechatTransferService.TransferResult tr = transferService.transferToBalance(
                    openid, outBillNo, cents, null,
                    "297裂变佣金提现 #" + w.getId(),
                    (realName == null || realName.trim().isEmpty()) ? null : realName.trim());

            if (tr == null) {
                r.put("success", false);
                r.put("message", "微信没返回结果，请稍后重试或到商户平台确认是否已受理");
                return r;
            }

            // ---- 第三步：按受理结果落库 ----
            String state = tr.state;
            boolean accepted = "ACCEPTED".equals(state) || "PROCESSING".equals(state)
                    || "WAIT_USER_CONFIRM".equals(state) || "SUCCESS".equals(state);
            if (!accepted) {
                // 微信明确拒了：不改状态，让店长看到失败原因
                r.put("success", false);
                r.put("message", "微信拒绝了这次转账：" + tr.raw);
                r.put("state", state);
                return r;
            }

            w.setOutBillNo(outBillNo);
            w.setTransferBillNo(tr.transferBillNo);
            w.setTransferStatus(state);
            w.setPackageInfo(tr.packageInfo);
            if (realName != null && !realName.trim().isEmpty()) w.setRealName(realName.trim());
            // ★ 只有微信 SUCCESS 才算打款完成；受理中先保持 PENDING，等回调改
            if ("SUCCESS".equals(state)) {
                w.setStatus("PAID");
                w.setPaidAt(LocalDateTime.now());
            }
            w.setTransferSceneId("1005");
            withdrawRepo.save(w);

            r.put("outBillNo", outBillNo);
            r.put("transferBillNo", tr.transferBillNo);
            r.put("state", state);
            r.put("packageInfo", tr.packageInfo);
            if ("SUCCESS".equals(state)) {
                r.put("message", "已打款成功");
            } else if ("WAIT_USER_CONFIRM".equals(state)) {
                r.put("message", "已提交，等对方在微信里确认收款");
            } else {
                r.put("message", "微信已受理（" + state + "），到账结果以微信回调为准");
            }
        } catch (Exception e) {
            // 转账异常必须如实说，不写"打款成功"
            r.put("success", false);
            r.put("message", "打款失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 4) 驳回（复用 FissionService，退余额逻辑不在这里重写）
    // ============================================================
    @PostMapping("/withdraws/{id}/reject")
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    public Map<String, Object> reject(@PathVariable Long id,
                                     @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            FissionWithdraw w = withdrawRepo.findById(id).orElse(null);
            if (w == null) { r.put("success", false); r.put("message", "提现记录不存在"); return r; }
            if (storeId != null && !storeId.equals(w.getStoreId())) {
                r.put("success", false);
                r.put("message", "这条提现不属于本店，不能处理");
                return r;
            }
            if (!"PENDING".equals(w.getStatus())) {
                r.put("success", false);
                r.put("message", "状态是 " + w.getStatus() + "，不能驳回");
                return r;
            }
            String remark = body == null || body.get("remark") == null ? ""
                    : String.valueOf(body.get("remark")).trim();
            if (remark.isEmpty()) {
                // 驳回原因会退回给用户，不能空着 —— 否则用户不知道为什么钱没到
                r.put("success", false);
                r.put("message", "请填驳回原因（会同步给顾客）");
                return r;
            }
            fissionService.rejectWithdraw(id, remark);
            r.put("message", "已驳回，金额已退回对方余额");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "驳回失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 内部
    // ============================================================
    private Map<String, Object> brief(FissionWithdraw w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.getId());
        m.put("userId", w.getUserId());
        m.put("planId", w.getPlanId());
        m.put("amount", w.getAmount());
        m.put("feeAmount", w.getFeeAmount());
        m.put("status", w.getStatus());
        m.put("statusCn", statusCn(w.getStatus()));
        m.put("payMethod", w.getPayMethod());
        m.put("payAccount", w.getPayAccount());
        m.put("realName", w.getRealName());
        m.put("auditRemark", w.getAuditRemark());
        m.put("transferStatus", w.getTransferStatus());
        m.put("outBillNo", w.getOutBillNo());
        m.put("transferBillNo", w.getTransferBillNo());
        m.put("transferErr", w.getTransferErr());
        m.put("createdAt", w.getCreatedAt() == null ? null : w.getCreatedAt().toString());
        m.put("paidAt", w.getPaidAt() == null ? null : w.getPaidAt().toString());
        m.put("createdText", w.getCreatedAt() == null ? null
                : w.getCreatedAt().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
        return m;
    }

    private String statusCn(String s) {
        if (s == null) return null;
        switch (s) {
            case "PENDING": return "待打款";
            case "PAID": return "已打款";
            case "REJECTED": return "已驳回";
            default: return s;
        }
    }
}
