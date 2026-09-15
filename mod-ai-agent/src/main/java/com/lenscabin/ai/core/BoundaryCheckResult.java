package com.lenscabin.ai.core;

import lombok.Data;

/**
 * 边界校验结果
 */
@Data
public class BoundaryCheckResult {
    /** 是否通过 */
    private boolean passed;

    /** 拦截原因（未通过时） */
    private String reason;

    /** 拦截代码 */
    private String code;

    public static BoundaryCheckResult pass() {
        BoundaryCheckResult r = new BoundaryCheckResult();
        r.setPassed(true);
        return r;
    }

    public static BoundaryCheckResult block(String reason) {
        BoundaryCheckResult r = new BoundaryCheckResult();
        r.setPassed(false);
        r.setReason(reason);
        r.setCode("BLOCKED");
        return r;
    }

    public static BoundaryCheckResult block(String code, String reason) {
        BoundaryCheckResult r = new BoundaryCheckResult();
        r.setPassed(false);
        r.setReason(reason);
        r.setCode(code);
        return r;
    }
}
