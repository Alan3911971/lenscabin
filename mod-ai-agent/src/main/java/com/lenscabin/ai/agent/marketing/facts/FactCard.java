package com.lenscabin.ai.agent.marketing.facts;

import lombok.Data;

/**
 * 事实卡（T4 内容 facts 溯源 · 阶段 A）。
 * 一条可被文案引用的客观事实，来源为既有业务表，factId 可反查到表+行+字段。
 *
 * factId 规则：{type}:{table}:{rowId}:{field}
 * 例：product:lc_merchant_product:3:lens_refractive_index
 *
 * 设计稿：docs/T4内容facts溯源_设计稿_v1.md §2.1
 * 红线：不建人工知识库、不让模型自证、catalog 实时装配不落快照表（§8）。
 */
@Data
public class FactCard {

    public static final String TYPE_PRODUCT = "product";
    public static final String TYPE_PACKAGE = "package";
    public static final String TYPE_STORE = "store";
    public static final String TYPE_ACTIVITY = "activity";

    /** {type}:{table}:{rowId}:{field} */
    private String factId;
    /** product / package / store / activity */
    private String type;
    /** 来源表名 */
    private String table;
    /** 来源行 id */
    private Long rowId;
    /** 来源字段名（数据库列名，如 lens_refractive_index） */
    private String field;
    /** 事实所属主体（商品名/套餐名/门店名），用于锚定 */
    private String subject;
    /** 归一化后的值（字符串承载，比较时按类型转换） */
    private String value;
    /** 展示文案（审核页用），如「折射率 1.67」 */
    private String display;
    /** 活动类事实的失效时间；过期即不得引用（null=长期有效） */
    private java.time.LocalDateTime validUntil;

    public static FactCard of(String type, String table, Long rowId, String field,
                              String subject, String value, String display) {
        FactCard c = new FactCard();
        c.setFactId(type + ":" + table + ":" + rowId + ":" + field);
        c.setType(type);
        c.setTable(table);
        c.setRowId(rowId);
        c.setField(field);
        c.setSubject(subject);
        c.setValue(value);
        c.setDisplay(display);
        return c;
    }
}
