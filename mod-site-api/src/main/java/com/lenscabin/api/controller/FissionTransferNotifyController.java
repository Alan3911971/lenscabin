package com.lenscabin.api.controller;

import com.lenscabin.saas.service.FissionService;
import com.lenscabin.saas.service.WechatTransferService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 知遇会员提现 - 微信「商家转账到零钱」结果回调。
 * <p>置于 /api/v1/public 下，绕过全局用户登录认证（微信主动 POST，无法携带本站用户 token）。
 * 身份通过微信回调签名 + 平台证书验真，见 {@link WechatTransferService#handleNotify}。</p>
 */
@RestController
@RequestMapping("/api/v1/public/fission")
public class FissionTransferNotifyController {

    private static final Logger log = LoggerFactory.getLogger(FissionTransferNotifyController.class);

    private final WechatTransferService wechatTransferService;
    private final FissionService fissionService;

    public FissionTransferNotifyController(WechatTransferService wechatTransferService,
                                           FissionService fissionService) {
        this.wechatTransferService = wechatTransferService;
        this.fissionService = fissionService;
    }

    /** 微信商家转账结果回调（公开，靠签名验真） */
    @PostMapping("/withdraw/notify")
    public ResponseEntity<String> transferNotify(HttpServletRequest request,
                                                 @RequestBody(required = false) String body) {
        try {
            String timestamp = request.getHeader("Wechatpay-Timestamp");
            String nonce = request.getHeader("Wechatpay-Nonce");
            String signature = request.getHeader("Wechatpay-Signature");
            String serialNo = request.getHeader("Wechatpay-Serial");
            Map<String, String> notify = wechatTransferService.handleNotify(
                    timestamp, nonce, body != null ? body : "", signature, serialNo);
            if (notify == null) {
                // 签名校验失败：返回 401，微信会按策略重试；但本系统以幂等 out_bill_no 兜底
                return ResponseEntity.status(401).body("signature verify failed");
            }
            fissionService.handleTransferNotify(notify);
            return ResponseEntity.ok("SUCCESS");
        } catch (Exception e) {
            log.error("商家转账回调处理异常", e);
            return ResponseEntity.status(500).body("error:" + e.getMessage());
        }
    }
}
