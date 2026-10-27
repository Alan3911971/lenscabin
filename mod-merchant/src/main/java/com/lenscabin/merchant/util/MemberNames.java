package com.lenscabin.merchant.util;

import com.lenscabin.common.entity.StoreMember;

/**
 * 会员显示名（MEMBER-NAME-002，2026-10-27）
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

    /** 手机尾号（不足 4 位返回 null） */
    public static String phoneTail(String phone) {
        if (phone == null) {
            return null;
        }
        String p = phone.trim();
        return p.length() >= 4 ? p.substring(p.length() - 4) : null;
    }
}
