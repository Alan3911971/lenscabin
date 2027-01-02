package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 店员端 App「新建入库单」与电脑后台 inbound-create.html 全量对齐契约
 * （2027-01-02，LC-APP-INBOUND-PC-ALIGN-0102，规矩 305）。
 *
 * <p>锁定四件事：
 *   A. 单据头与 PC 逐项一致：入库单号只读、入库方式四选一、供应商采购必填+历史、
 *      采购人、本门店仓、服务器制单日期、备注；
 *   B. 商品池与明细：进价默认取门店可见结算价（不下发总部 cost_price）、
 *      卡片「＋」直接加明细、明细小计、合计数量与入库成本；
 *   C. 服务端严格模式与 PC 同口径：采购供应商必填、进价不得空/负、写齐仓库字段、
 *      10 秒防重复；同时保留 s-aierp 文本解析建单的宽松兼容；
 *   D. 视觉增量严格限定 #s-erpnew，不污染商品页。
 */
class StoreAppInboundPcAlignTest {

    private static final String NEW_JS = "_app_v2/_live_js/page-erpnew.js";
    private static final String CORE_JS = "_app_v2/_live_js/app-core.js";
    private static final String CSS = "_app_v2/_live/erpnew-v5.css";
    private static final String GOODS_HTML = "_app_v2/_live/goods.html";
    private static final String READ_CTRL =
            "mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppReadController.java";
    private static final String WRITE_CTRL =
            "mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppWriteController.java";

    private String readRepo(String rel) throws Exception {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) return Files.readString(p, StandardCharsets.UTF_8);
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + rel);
        return "";
    }

    @Test
    void inboundHeaderMatchesPcCreateForm() throws Exception {
        String js = readRepo(NEW_JS);
        assertTrue(js.contains("readonlyHtml('入库单号', '保存后自动生成'"), "缺少只读入库单号");
        assertTrue(js.contains("selectHtml('入库方式', 'inboundType'"), "缺少入库方式下拉");
        assertTrue(readRepo(READ_CTRL).contains("{\"PURCHASE\", \"采购入库\"}"), "缺少采购入库字典");
        assertTrue(readRepo(READ_CTRL).contains("{\"TRANSFER\", \"调拨入库\"}"), "缺少调拨入库字典");
        assertTrue(readRepo(READ_CTRL).contains("{\"RETURN\", \"退货入库\"}"), "缺少退货入库字典");
        assertTrue(js.contains("list=\"newSupplierHistory\""), "供应商缺少历史候选 datalist");
        assertTrue(js.contains("采购入库必须填写供应商"), "前端未提示采购入库供应商必填");
        assertTrue(js.contains("selectHtml('采购人', 'purchaser'"), "缺少采购人下拉");
        assertTrue(js.contains("readonlyHtml('入库仓库'"), "缺少本门店仓展示");
        assertTrue(js.contains("readonlyHtml('制单日期'"), "缺少服务器制单日期展示");
        assertTrue(js.contains("fieldHtml('备注', 'remark'"), "缺少备注");
    }

    @Test
    void inboundItemsUseSupplyPriceAndShowSubtotalAndTotal() throws Exception {
        String js = readRepo(NEW_JS);
        String css = readRepo(CSS);
        assertTrue(js.contains("costPrice: costOk ? costNum.toFixed(2) : ''"),
                "商品池未消费门店可见结算价作为默认进价");
        assertTrue(js.contains("进价默认取商品结算价"), "口径提示未说明进价来源");
        assertTrue(js.contains("'进价 ' + moneyText(Number(p.costPrice))"), "选品卡片未显示进价");
        assertTrue(js.contains("data-e5add="), "选品卡片缺少点「＋」直接添加");
        assertTrue(js.contains("小计 ' + moneyText("), "明细行缺少小计");
        assertTrue(js.contains("合计数量 <b>' + sumQty()"), "缺少合计数量");
        assertTrue(js.contains("入库成本 <b>' + moneyText(sumAmount())"), "缺少入库成本合计");
        assertTrue(js.contains("moneyText(sumAmount())"), "缺少入库成本计算");
        assertTrue(css.contains("#s-erpnew .e5-pickcost"), "缺少进价样式");
        assertTrue(css.contains("#s-erpnew .e5-pickplus"), "缺少「＋」按钮样式");
        assertTrue(css.contains("#s-erpnew .e5-sub"), "缺少小计样式");
        assertTrue(css.contains("#s-erpnew .e5-total"), "缺少合计条样式");
        String cssBody = css.replaceAll("(?s)/\\*.*?\\*/", "");
        assertFalse(cssBody.contains("#s-goods"), "入库对齐样式不得命中商品页");
    }

    @Test
    void inboundSubmitSendsStrictAndPcHeaderFields() throws Exception {
        String js = readRepo(NEW_JS);
        assertTrue(js.contains("strict: true,"), "新建入库单表单未启用严格校验");
        assertTrue(js.contains("inboundType: S.form.inboundType || 'PURCHASE'"), "未提交入库方式");
        assertTrue(js.contains("purchaser: S.form.purchaser"), "未提交采购人");
        assertTrue(js.contains("'「' + S.items[i].name + '」未维护进价，请手填进价'"), "前端未拦空进价");
        assertTrue(js.contains("'保存入库单'"), "按钮文案未与电脑端对齐");
        assertTrue(js.contains("AppApi.inboundMeta()"), "未加载单头元信息");
        assertTrue(readRepo(CORE_JS).contains("inboundMeta: function ()"),
                "AppApi 未登记 inboundMeta");
        assertTrue(readRepo(GOODS_HTML).contains("page-erpnew.js?v=20270102inboundpc"),
                "goods.html 脚本版本戳未推进");
    }

    @Test
    void backendInboundMetaIsStoreScopedAndMatchesPcDictionary() throws Exception {
        String read = readRepo(READ_CTRL);
        assertTrue(read.contains("@GetMapping(\"/inventory/inbound/meta\")"), "缺少入库单头元信息接口");
        assertTrue(read.contains("Long storeId = requireStore();"), "元信息接口未做门店隔离");
        assertTrue(read.contains("r.put(\"todayText\""), "未下发服务器制单日期");
        assertTrue(read.contains("r.put(\"purchaser\", MerchantAppContext.currentRealName())"),
                "未下发当前采购人");
        assertTrue(read.contains("r.put(\"staff\""), "未下发本店员工");
        assertTrue(read.contains("r.put(\"suppliers\""), "未下发历史供应商");
        assertTrue(read.contains("wh.put(\"warehouseType\", \"STORE\")"), "仓库类型不是门店仓");
        assertTrue(read.contains("wh.put(\"warehouseId\", storeId)"), "仓库 ID 不是当前门店");
        assertTrue(read.contains("{\"STOCKTAKE_PROFIT\", \"盘盈入库\"}"), "入库方式字典与 PC 不一致");
    }

    @Test
    void backendStrictCreateMatchesPcRulesAndKeepsAiParseCompatible() throws Exception {
        String write = readRepo(WRITE_CTRL);
        assertTrue(write.contains("boolean strict = Boolean.TRUE.equals(body.get(\"strict\"));"),
                "后端未区分严格模式");
        assertTrue(write.contains("if (strict && \"PURCHASE\".equals(type) && supplier.isEmpty())"),
                "采购入库供应商必填未生效");
        assertTrue(write.contains("if (unitPrice == null && !strict) unitPrice = BigDecimal.ZERO;"),
                "文本解析建单宽松兼容被破坏");
        assertTrue(write.contains("「\" + p.getName() + \"」未维护进价，请手填进价"),
                "严格模式未拦空/负进价");
        assertTrue(write.contains("o.setWarehouseType(warehouseType)"), "未写仓库类型");
        assertTrue(write.contains("o.setWarehouseId(warehouseId)"), "未写仓库 ID");
        assertTrue(write.contains("o.setWarehouseName(warehouseName)"), "未写仓库名称");
        assertTrue(write.contains("o.setCreatedBy(purchaser.isEmpty() ? currentStaffName() : purchaser)"),
                "采购人未按表单落库");
        assertTrue(write.contains("LocalDateTime threshold = now.minusSeconds(10);"),
                "缺少 10 秒防重复");
        assertTrue(write.contains("已存在相同入库单 "), "防重复提示未与 PC 对齐");
        assertTrue(write.contains("row.put(\"productCode\""), "itemsJson 未补商品编码（PC 口径）");
        assertTrue(write.contains("row.put(\"image\""), "itemsJson 未补商品主图（PC 口径）");
        assertFalse(write.contains("p.getCostPrice()"), "门店入库写路径不得触碰总部成本价");
    }
}
