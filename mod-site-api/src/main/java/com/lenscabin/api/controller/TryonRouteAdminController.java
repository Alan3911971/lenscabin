package com.lenscabin.api.controller;

import com.lenscabin.saas.service.HuoshanTryonService;
import com.lenscabin.saas.service.SaasConfigService;
import com.lenscabin.saas.service.TryonRouteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * P1.2-S-c：试戴主备治理的只读状态与手动回主入口（运行在 8081，与试戴调用同进程）。
 *
 * <p><b>为什么放在 8081</b>：Governor 是进程内存态（S3 §2.6），状态只存在于实际执行试戴的进程里。
 * 放到 8089 只能读到另一个进程的空状态，属错误的「全局共识」。</p>
 *
 * <p><b>鉴权</b>：请求头 {@code X-Internal-Token} 必须等于 {@code lc_saas_config.internal.api.token}；
 * 该键缺失或为空时<b>整个接口拒绝</b>（默认不可用，避免公网裸奔）。用常量时间比较。</p>
 */
@RestController
@RequestMapping("/api/internal/tryon/route")
public class TryonRouteAdminController {

    private static final Logger log = LoggerFactory.getLogger(TryonRouteAdminController.class);

    /** 内部调用令牌所在键；未配置即视为接口关闭。 */
    private static final String K_INTERNAL_TOKEN = "internal.api.token";

    private final TryonRouteService routeService;
    private final HuoshanTryonService tryonService;
    private final SaasConfigService config;

    public TryonRouteAdminController(TryonRouteService routeService,
                                     HuoshanTryonService tryonService,
                                     SaasConfigService config) {
        this.routeService = routeService;
        this.tryonService = tryonService;
        this.config = config;
    }

    /** 只读状态：治理开关、状态、计数、阈值、备块可用性。 */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status(
            @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        if (!authorized(token)) {
            return denied();
        }
        boolean standbyUsable = tryonService.isStandbyBlockUsable();
        TryonRouteService.Status s = routeService.status(standbyUsable);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("state", s.state());
        data.put("governanceEnabled", s.governanceEnabled());
        data.put("forcePrimary", s.forcePrimary());
        data.put("failCount", s.failCount());
        data.put("successStreak", s.successStreak());
        data.put("degradedSinceMs", s.degradedSinceMs());
        data.put("faildownThreshold", s.faildownThreshold());
        data.put("minStandbySeconds", s.minStandbySeconds());
        data.put("authFailDegrade", s.authFailDegrade());
        data.put("autoFailbackEnabled", s.autoFailbackEnabled());
        data.put("probeSuccessStreak", s.probeSuccessStreak());
        data.put("standbyAvailable", s.standbyAvailable());
        data.put("standbyBlock", s.standbyBlock());
        data.put("note", "进程内存态，重启清零；低流量/零主样本停留备属预期（D4）");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", data);
        return ResponseEntity.ok(body);
    }

    /** 手动回主（D4 主要回切手段）；记录操作人与原因。 */
    @PostMapping("/recover")
    public ResponseEntity<Map<String, Object>> recover(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestBody(required = false) Map<String, String> body) {
        if (!authorized(token)) {
            return denied();
        }
        String operator = body == null ? null : body.get("operator");
        String reason = body == null ? null : body.get("reason");

        routeService.manualRecover(operator == null || operator.isBlank() ? "internal-api" : operator, reason);
        log.warn("[AI试戴治理] 收到手动回主请求 operator={} reason={}", operator, reason);

        boolean standbyUsable = tryonService.isStandbyBlockUsable();
        TryonRouteService.Status s = routeService.status(standbyUsable);
        Map<String, Object> body2 = new LinkedHashMap<>();
        body2.put("success", true);
        body2.put("message", "已回主");
        body2.put("state", s.state());
        body2.put("failCount", s.failCount());
        return ResponseEntity.ok(body2);
    }

    private ResponseEntity<Map<String, Object>> denied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("success", false, "message", "forbidden"));
    }

    /** 令牌缺失或未配置一律拒绝；常量时间比较避免时序侧信道。 */
    private boolean authorized(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        String expected;
        try {
            expected = config.get(K_INTERNAL_TOKEN, "");
        } catch (Exception e) {
            return false;
        }
        if (expected == null || expected.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }
}
