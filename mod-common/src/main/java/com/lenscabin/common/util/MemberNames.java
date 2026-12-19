package com.lenscabin.common.util;

import com.lenscabin.common.entity.StoreMember;

/**
 * 会员显示名（MEMBER-NAME-003，2026-10-27 从 mod-merchant 上提到 mod-common）
 *
 * 背景：lc_store_member.name 的语义是「商家录入的顾客姓名」，lc_store_member.wechat_nickname
 * 是「用户自称的微信/抖音昵称」。旧版登录逻辑在 name 为空时把微信昵称灌进 name，导致同一列
 * 混装三类内容（真名 / 用户昵称 / LensCabin会员8297 这种系统兜底串），商家在顾客列表里
 * 分不清哪个是人名。
 *
 * B 档改法：写入端不再把昵称写进 name（真名只由商家录入），显示端统一走这里做四级降级：
 *   商家真名 → 微信/抖音昵称 → 手机尾号 → 未命名顾客
 *
 * 历史兜底串（LensCabin会员XXXX）视同空值——它不是人名，不该当真名显示。
 *
 * 为什么放在 mod-common：商家端（mod-merchant）、顾客端（mod-site-api）、SaaS 后台（mod-admin）
 * 三处都要读同一个会员表，降级口径必须只有一份实现，否则三端显示会各说各话。
 */
public final class MemberNames {

    /** 商家录入的真名 */
    public static final String REAL = "REAL";
    /** 微信/抖音昵称 */
    public static final String WECHAT = "WECHAT";
    /** 手机尾号 */
    public static final String PHONE = "PHONE";
    /** 什么都没有 */
    public static final String NONE = "NONE";

    private static final String FALLBACK_PREFIX = "LensCabin会员";
    private static final String UNNAMED = "未命名顾客";

    private MemberNames() {
    }

    /** 是否为空或系统生成的占位串（不当真名用） */
    public static boolean isPlaceholder(String name) {
        if (name == null) {
            return true;
        }
        String t = name.trim();
        if (t.isEmpty()) {
            return true;
        }
        return t.startsWith(FALLBACK_PREFIX) || UNNAMED.equals(t);
    }

    /** 显示名来自哪一档，前端用它区分「真名」和「微信昵称」 */
    public static String source(StoreMember m) {
        if (m == null) {
            return NONE;
        }
        if (!isPlaceholder(m.getName())) {
            return REAL;
        }
        if (m.getWechatNickname() != null && !m.getWechatNickname().trim().isEmpty()) {
            return WECHAT;
        }
        if (m.getPhone() != null && m.getPhone().trim().length() >= 4) {
            return PHONE;
        }
        return NONE;
    }

    /** 四级降级后的显示名，永不为空（最差返回「未命名顾客」） */
    public static String of(StoreMember m) {
        if (m == null) {
            return UNNAMED;
        }
        if (!isPlaceholder(m.getName())) {
            return m.getName().trim();
        }
        String nick = m.getWechatNickname();
        if (nick != null && !nick.trim().isEmpty()) {
            return nick.trim();
        }
        String phone = m.getPhone();
        if (phone != null) {
            String p = phone.trim();
            if (p.length() >= 4) {
                return "尾号" + p.substring(p.length() - 4);
            }
        }
        return UNNAMED;
    }

    /**
     * 只取「真名」档：占位串/空值一律返回空串。
     * 给 /auth/me 这类「服务端不替前端做降级」的接口用 —— 前端有自己的 name→nickname→尾号 三级，
     * 服务端若把尾号塞进 name，会抢在 nickname 前面显示，反而丢掉真昵称。
     */
    public static String realNameOrEmpty(StoreMember m) {
        if (m == null || isPlaceholder(m.getName())) {
            return "";
        }
        return m.getName().trim();
    }

    /** 手机尾号（不足 4 位返回 null） */
    public static String phoneTail(String phone) {
        if (phone == null) {
            return null;
        }
        String p = phone.trim();
        return p.length() >= 4 ? p.substring(p.length() - 4) : null;
    }
}
