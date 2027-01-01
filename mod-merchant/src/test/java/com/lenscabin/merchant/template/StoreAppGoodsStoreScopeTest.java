package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 店员端 App 商品门店隔离契约（2027-01-01，LC-APP-GOODS-STORE-SCOPE-0101）。
 *
 * 口径：商品页 = 商家商品库同步（source_store_id IS NULL）+ 本门店新建（= 当前 storeId），
 * 不含其它门店新建的商品；商家后台商品库仍按 factoryId 看全量。
 * 纯静态断言，不起 Spring、不连库。
 */
class StoreAppGoodsStoreScopeTest {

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
    void entityAndRepository_declareStoreOwnershipAndVisibleQueries() throws Exception {
        String entity = readRepo("mod-common/src/main/java/com/lenscabin/common/entity/MerchantProduct.java");
        assertTrue(entity.contains("@Column(name = \"source_store_id\")"),
                "MerchantProduct 缺少 source_store_id 列映射");
        assertTrue(entity.contains("private Long sourceStoreId;"), "MerchantProduct 缺少 sourceStoreId 字段");

        String repo = readRepo("mod-common/src/main/java/com/lenscabin/common/repository/MerchantProductRepository.java");
        assertTrue(repo.contains("findByFactoryVisibleToStore("), "缺少按门店可见的商家商品查询");
        assertTrue(repo.contains("findByStatusVisibleToStore("), "缺少按门店可见的在架商品查询");
        assertTrue(repo.contains("p.sourceStoreId IS NULL OR p.sourceStoreId = :storeId"),
                "可见查询必须同时包含商家库同步（NULL）与本店新建（= storeId）");
    }

    @Test
    void allAppProductCreateEntries_stampCurrentStoreId() throws Exception {
        String quickCreate = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppReadController.java");
        String ai = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppAiController.java");
        String intake = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppProductIntakeController.java");
        for (String[] pair : new String[][]{
                {"quickCreate", quickCreate}, {"AI 自定义商品自动建档", ai}, {"拍照/录入建档", intake}}) {
            assertTrue(pair[1].contains("setSourceStoreId(storeId)"),
                    pair[0] + " 建档时未写入当前门店 ID");
        }
    }

    @Test
    void appProductReads_excludeOtherStoreNewProducts() throws Exception {
        String shelf = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppProductShelfController.java");
        String ai = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppAiController.java");
        String read = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppReadController.java");
        String write = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppWriteController.java");

        assertEquals(2, shelf.split("findByFactoryVisibleToStore\\(factoryId, storeId\\)", -1).length - 1,
                "商品页 /shelf-list 与 /incomplete 均须按门店可见查询");
        assertTrue(ai.contains("findByFactoryVisibleToStore(factoryId, storeId)"),
                "AI 选品池与同名复用须按门店可见查询");
        assertTrue(read.contains("findByStatusVisibleToStore(\"ACTIVE\", storeId)"),
                "App GET /products 须按门店可见查询");
        assertTrue(write.contains("findByStatusVisibleToStore(\"ACTIVE\", storeId)"),
                "App 开单选品池须按门店可见查询");
    }

    @Test
    void crossStoreWriteAndComplete_areBlocked() throws Exception {
        String shelfService = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/service/StoreShelfService.java");
        String shelfCtrl = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppProductShelfController.java");
        for (String src : new String[]{shelfService, shelfCtrl}) {
            assertTrue(src.contains("p.getSourceStoreId() != null && !p.getSourceStoreId().equals(storeId)"),
                    "缺少跨门店新建商品的操作拦截");
            assertTrue(src.contains("无权操作其它门店新建的商品"), "跨门店拦截缺少明确提示");
        }
    }

    @Test
    void merchantAdminProductLibrary_stillSeesWholeFactory() throws Exception {
        String admin = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantProductController.java");
        assertFalse(admin.contains("findByFactoryVisibleToStore"),
                "商家后台商品库不得按单店过滤，仍须按 factoryId 看全量");
    }
}
