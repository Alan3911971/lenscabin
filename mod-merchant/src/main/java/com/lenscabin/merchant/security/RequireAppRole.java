package com.lenscabin.merchant.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 店员端 App 接口的角色闸门（2026-11-09 新增）。
 *
 * <p>为什么做成注解而不是在每个方法里写 if：
 * 原先 {@code MerchantAppWriteController} / {@code MerchantFissionAppApiController} 里
 * {@code MANAGER} 出现 <b>0 次</b>，任何普通店员（或被伪造的 token）都能调提现打款、
 * 退款审核、发货、改加工工费。零散地补 if 有两个问题：
 * <ol>
 *   <li>新增接口时容易忘（忘了就是静默放开，没有任何提示）；</li>
 *   <li>403 的返回体各写各的，前端没法统一处理。</li>
 * </ol>
 * 做成注解后，校验点唯一（{@code MerchantAppAuthInterceptor}），返回体统一，
 * 且「这个接口谁能调」写在方法上方，代码评审时一眼可见。
 *
 * <p>用法：贴在 Controller 方法上（贴类上表示整个类同一档位）。
 * <pre>
 *   &#64;PostMapping("/refund/audit")
 *   &#64;RequireAppRole(Level.MANAGER)
 *   public Map&lt;String, Object&gt; auditRefund(...)
 * </pre>
 *
 * <p>注意：这里只判角色，不判门店归属。门店隔离仍由各方法自己的 storeId 校验负责，
 * 两者是不同维度，缺一不可。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireAppRole {

    Level value();

    enum Level {
        /** 仅店长/管理员：MANAGER、STORE_ADMIN、FACTORY_ADMIN、OWNER */
        MANAGER,
        /** 店长或店员：上面四种 + STAFF。**不含 GUIDE（导购）**——导购只做开单与顾客服务 */
        OPERATOR,
        /** 登录即可（默认，等价于不标注） */
        ANY
    }
}
