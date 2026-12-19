package com.lenscabin.saas.api;

import com.lenscabin.common.entity.MemberWallet;
import com.lenscabin.common.entity.WalletTransaction;
import com.lenscabin.saas.service.MemberWalletService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 顾客钱包 API - 余额按商家隔离（WALLET-BE-002）
 * <ul>
 *   <li>GET  /api/v1/saas/wallet/list?memberId=      钱包列表(按商家分组)</li>
 *   <li>GET  /api/v1/saas/wallet/balance?memberId=&storeId=  指定商家余额</li>
 *   <li>GET  /api/v1/saas/wallet/transactions?memberId=&storeId=  指定商家流水(仅该商家)</li>
 *   <li>POST /api/v1/saas/wallet/pay  消费扣款(仅限归属商家钱包)</li>
 * </ul>
 *
 * @author reasonix
 * @since 2026-08-19 (BE-002 源码补推, N27 升级)
 */
@RestController
@RequestMapping("/api/v1/saas/wallet")
public class WalletApiController {

    private final MemberWalletService walletService;

    public WalletApiController(MemberWalletService walletService) {
        this.walletService = walletService;
    }

    /**
     * 钱包列表(按商家分组)
     * GET /api/v1/saas/wallet/list?memberId={id}
     */
    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long memberId) {
        Map<String, Object> r = new HashMap<>();
        List<MemberWallet> wallets = walletService.getWalletsByMember(memberId);
        r.put("success", true);
        r.put("count", wallets.size());
        r.put("list", wallets);
        return ResponseEntity.ok(r);
    }

    /**
     * 指定商家余额
     * GET /api/v1/saas/wallet/balance?memberId={id}&storeId={id}
     */
    @GetMapping("/balance")
    public ResponseEntity<Map<String, Object>> balance(@RequestParam Long memberId,
                                                       @RequestParam Long storeId) {
        Map<String, Object> r = new HashMap<>();
        MemberWallet wallet = walletService.getByStore(memberId, storeId);
        if (wallet == null) {
            r.put("success", true);
            r.put("exists", false);
            r.put("memberId", memberId);
            r.put("storeId", storeId);
            r.put("cashBalance", BigDecimal.ZERO);
            r.put("bonusBalance", BigDecimal.ZERO);
            r.put("totalBalance", BigDecimal.ZERO);
            return ResponseEntity.ok(r);
        }
        r.put("success", true);
        r.put("exists", true);
        r.put("walletId", wallet.getId());
        r.put("memberId", wallet.getMemberId());
        r.put("storeId", wallet.getStoreId());
        r.put("cashBalance", wallet.getCashBalance());
        r.put("bonusBalance", wallet.getBonusBalance());
        r.put("frozenBalance", wallet.getFrozenBalance());
        r.put("totalBalance", wallet.getTotalBalance());
        return ResponseEntity.ok(r);
    }

    /**
     * 指定商家流水(仅该商家钱包)
     * GET /api/v1/saas/wallet/transactions?memberId={id}&storeId={id}
     */
    @GetMapping("/transactions")
    public ResponseEntity<Map<String, Object>> transactions(@RequestParam Long memberId,
                                                            @RequestParam Long storeId) {
        Map<String, Object> r = new HashMap<>();
        List<WalletTransaction> txs = walletService.getTransactionsByMemberStore(memberId, storeId);
        r.put("success", true);
        r.put("count", txs.size());
        r.put("list", txs);
        return ResponseEntity.ok(r);
    }

    /**
     * 消费扣款(仅限归属商家钱包)
     * POST /api/v1/saas/wallet/pay  body: {"memberId":1,"storeId":4,"amount":100,"orderId":888}
     */
    @PostMapping("/pay")
    public ResponseEntity<Map<String, Object>> pay(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        Long memberId = parseLong(body.get("memberId"));
        Long storeId = parseLong(body.get("storeId"));
        BigDecimal amount = parseDecimal(body.get("amount"));
        Long orderId = parseLong(body.get("orderId"));
        if (memberId == null || storeId == null || amount == null) {
            r.put("success", false);
            r.put("error", "参数错误：memberId/storeId/amount 必填");
            return ResponseEntity.badRequest().body(r);
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            r.put("success", false);
            r.put("error", "金额必须大于 0");
            return ResponseEntity.badRequest().body(r);
        }
        boolean ok = walletService.pay(memberId, storeId, amount, orderId);
        if (!ok) {
            r.put("success", false);
            r.put("error", "余额不足");
            return ResponseEntity.ok(r);
        }
        MemberWallet wallet = walletService.getByStore(memberId, storeId);
        r.put("success", true);
        r.put("message", "扣款成功");
        r.put("remainingBalance", wallet != null ? wallet.getTotalBalance() : BigDecimal.ZERO);
        return ResponseEntity.ok(r);
    }

    private static Long parseLong(Object o) {
        if (o == null) return null;
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static BigDecimal parseDecimal(Object o) {
        if (o == null) return null;
        try {
            return new BigDecimal(String.valueOf(o).trim());
        } catch (Exception e) {
            return null;
        }
    }
}
