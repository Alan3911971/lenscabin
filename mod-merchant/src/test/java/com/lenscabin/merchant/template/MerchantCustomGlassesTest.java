package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 定制眼镜按单生产闭环回归测试（2026-12-26）。
 *
 * 业务口径：商品勾选「定制眼镜」→ 各门店顾客下单自动打标 → 商家按门店客户订单逐单生产
 *          → 门店在小程序后台「生产过程」查看本店定制订单的真实加工节点。
 * 纯静态断言：不起 Spring、不连库。
 */
class MerchantCustomGlassesTest {

    private String res(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "资源缺失: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void customFields_existOnProductAndOrder() throws Exception {
        Class<?> product = Class.forName("com.lenscabin.common.entity.MerchantProduct");
        Class<?> order = Class.forName("com.lenscabin.common.entity.SpectacleOrder");
        assertNotNull(product.getDeclaredField("isCustom"), "商品缺少定制眼镜字段 isCustom");
        assertNotNull(order.getDeclaredField("isCustomOrder"), "订单缺少定制订单字段 isCustomOrder");
    }

    @Test
    void merchantProductForm_hasCustomSwitchAndSave() throws Exception {
        String tpl = res("templates/merchant/products.html");
        assertTrue(tpl.contains("定制眼镜"), "商品后台缺少定制眼镜开关");
        assertTrue(tpl.contains("id=\"isCustom\""), "商品表单缺少 isCustom 控件");
        assertTrue(tpl.contains("formData.set('isCustom'"), "取消勾选定制眼镜时未显式提交 false");
        assertTrue(tpl.contains("class=\"custom-tag\""), "商品列表缺少「定制」标识");
    }

    @Test
    void productionBoard_hasCustomQueue() throws Exception {
        String tpl = res("templates/merchant/production.html");
        assertTrue(tpl.contains("定制眼镜"), "生产管理缺少定制眼镜筛选入口");
        assertTrue(tpl.contains("class=\"prod-tag is-custom\""), "生产队列缺少「定制」标签");
    }

    @Test
    void miniProgramAdmin_hasProductionProcessPage() throws Exception {
        String app = readRepo("lenscabin-miniapp/app.json");
        assertTrue(app.contains("pages/store-admin/production/index"), "小程序未注册生产过程页");
        String home = readRepo("lenscabin-miniapp/pages/store-admin/home/index.wxml");
        assertTrue(home.contains("goProduction"), "小程序后台首页缺少生产过程入口");
        String page = readRepo("lenscabin-miniapp/pages/store-admin/production/index.wxml");
        assertTrue(page.contains("tl-row"), "生产过程页缺少节点时间线");
        String js = readRepo("lenscabin-miniapp/pages/store-admin/production/index.js");
        assertTrue(js.contains("/custom-production"), "生产过程页未调用定制订单生产接口");
    }

    @Test
    void customProductionApi_isStoreScoped() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppReadController.java");
        assertTrue(src.contains("\"/custom-production\""), "缺少定制生产过程接口");
        assertTrue(src.contains("cb.isTrue(root.get(\"isCustomOrder\"))"), "生产过程接口未按定制订单过滤");
        assertTrue(src.contains("requireStore()"), "生产过程接口未锁定本店");
    }

    private String readRepo(String rel) throws Exception {
        java.nio.file.Path cur = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            java.nio.file.Path p = cur.resolve(rel);
            if (java.nio.file.Files.isRegularFile(p)) {
                return java.nio.file.Files.readString(p, StandardCharsets.UTF_8);
            }
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + rel);
        return "";
    }
}
