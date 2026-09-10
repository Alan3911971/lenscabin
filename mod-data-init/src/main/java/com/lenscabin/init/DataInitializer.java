package com.lenscabin.init;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;

@Component
public class DataInitializer implements CommandLineRunner {

    private final StoreRepository storeRepository;
    private final StoreStaffRepository staffRepository;
    private final FrameRepository frameRepository;
    private final LensProductRepository lensProductRepository;
    private final StoreFrameInventoryRepository inventoryRepository;
    private final StoreQuotaTryonRepository quotaTryonRepository;
    private final StoreQuotaModelRepository quotaModelRepository;
    private final WholesaleQuotaTryonRepository wholesaleTryonRepository;
    private final WholesaleQuotaModelRepository wholesaleModelRepository;
    private final QuotaPurchaseRepository quotaPurchaseRepository;
    private final UserRepository siteUserRepository;
    private final FactoryRepository factoryRepository;
    private final SiteRepository siteRepository;
    private final TryonDeviceRepository tryonDeviceRepository;

    public DataInitializer(StoreRepository storeRepository,
                           StoreStaffRepository staffRepository,
                           FrameRepository frameRepository,
                           LensProductRepository lensProductRepository,
                           StoreFrameInventoryRepository inventoryRepository,
                           StoreQuotaTryonRepository quotaTryonRepository,
                           StoreQuotaModelRepository quotaModelRepository,
                           WholesaleQuotaTryonRepository wholesaleTryonRepository,
                           WholesaleQuotaModelRepository wholesaleModelRepository,
                           QuotaPurchaseRepository quotaPurchaseRepository,
                           UserRepository siteUserRepository,
                           FactoryRepository factoryRepository,
                           SiteRepository siteRepository,
                           TryonDeviceRepository tryonDeviceRepository) {
        this.storeRepository = storeRepository;
        this.staffRepository = staffRepository;
        this.frameRepository = frameRepository;
        this.lensProductRepository = lensProductRepository;
        this.inventoryRepository = inventoryRepository;
        this.quotaTryonRepository = quotaTryonRepository;
        this.quotaModelRepository = quotaModelRepository;
        this.wholesaleTryonRepository = wholesaleTryonRepository;
        this.wholesaleModelRepository = wholesaleModelRepository;
        this.quotaPurchaseRepository = quotaPurchaseRepository;
        this.siteUserRepository = siteUserRepository;
        this.factoryRepository = factoryRepository;
        this.siteRepository = siteRepository;
        this.tryonDeviceRepository = tryonDeviceRepository;
    }

    @Override
    public void run(String... args) {
        if (storeRepository.count() > 0) return;

        Store store = new Store();
        store.setFactoryId(1L);
        store.setStoreName("Demo门店-旗舰店");
        store.setAddress("北京市朝阳区XX路100号");
        store.setPhone("010-88888888");
        store.setStoreType("SELF");
        store.setStoreLevel("A");
        store.setBusinessHours("09:00-21:00");
        storeRepository.save(store);

        StoreStaff manager = new StoreStaff();
        manager.setStoreId(store.getId()); manager.setUsername("admin");
        manager.setPassword("");
        manager.setRealName("店长张"); manager.setRole("MANAGER");
        staffRepository.save(manager);

        Frame f1 = new Frame(); f1.setFactoryId(1L); f1.setName("经典TR90轻量款");
        f1.setBrand("LensCabin"); f1.setFrameMaterial("TR90"); f1.setFrameColor("黑色");
        f1.setFrameShape("圆"); f1.setSource("SELF"); f1.setSupplyPrice(new BigDecimal("80"));
        f1.setRetailPrice(new BigDecimal("199")); f1.setStock(50);
        frameRepository.save(f1);

        Frame f2 = new Frame(); f2.setFactoryId(1L); f2.setName("钛合金商务款");
        f2.setBrand("LensCabin"); f2.setFrameMaterial("钛合金"); f2.setFrameColor("银色");
        f2.setFrameShape("方"); f2.setSource("SELF"); f2.setSupplyPrice(new BigDecimal("150"));
        f2.setRetailPrice(new BigDecimal("399")); f2.setStock(30);
        frameRepository.save(f2);

        Frame f3 = new Frame(); f3.setFactoryId(1L); f3.setName("暴龙经典款");
        f3.setBrand("暴龙"); f3.setFrameMaterial("板材"); f3.setFrameColor("黑色");
        f3.setFrameShape("方"); f3.setSource("PURCHASE"); f3.setSupplyPrice(new BigDecimal("200"));
        f3.setRetailPrice(new BigDecimal("599")); f3.setStock(20);
        frameRepository.save(f3);

        LensProduct l1 = new LensProduct(); l1.setFactoryId(1L);
        l1.setName("明月1.56防蓝光"); l1.setBrand("明月"); l1.setRefractiveIndex("1.56");
        l1.setFeatures("防蓝光"); l1.setSupplyPrice(new BigDecimal("30")); l1.setRetailPrice(new BigDecimal("99"));
        lensProductRepository.save(l1);

        LensProduct l2 = new LensProduct(); l2.setFactoryId(1L);
        l2.setName("蔡司1.60防蓝光"); l2.setBrand("蔡司"); l2.setRefractiveIndex("1.60");
        l2.setFeatures("防蓝光"); l2.setSupplyPrice(new BigDecimal("120")); l2.setRetailPrice(new BigDecimal("399"));
        lensProductRepository.save(l2);

        StoreFrameInventory inv1 = new StoreFrameInventory();
        inv1.setStoreId(store.getId()); inv1.setFrameId(f1.getId());
        inv1.setFrameName(f1.getName()); inv1.setQuantity(10);
        inventoryRepository.save(inv1);

        StoreQuotaTryon qt = new StoreQuotaTryon();
        qt.setStoreId(store.getId()); qt.setBalance(500); qt.setTotalRecharged(500);
        quotaTryonRepository.save(qt);

        StoreQuotaModel qm = new StoreQuotaModel();
        qm.setStoreId(store.getId()); qm.setBalance(100000L); qm.setTotalRecharged(100000L);
        quotaModelRepository.save(qm);
        // ======== 额度体系Demo数据 ========
        WholesaleQuotaTryon wqt = new WholesaleQuotaTryon();
        wqt.setFactoryId(1L); wqt.setTotalPurchased(10000);
        wqt.setBalance(10000); wqt.setTotalDistributed(500);
        wholesaleTryonRepository.save(wqt);

        WholesaleQuotaModel wqm = new WholesaleQuotaModel();
        wqm.setFactoryId(1L); wqm.setTotalPurchased(5000000L);
        wqm.setBalance(4900000L); wqm.setTotalDistributed(100000L);
        wholesaleModelRepository.save(wqm);

        // Demo采购记录
        QuotaPurchase p1 = new QuotaPurchase();
        p1.setFactoryId(1L); p1.setQuotaType("TRYON");
        p1.setTryonAmount(10000); p1.setUnitPrice(new BigDecimal("0.05"));
        p1.setTotalAmount(new BigDecimal("500.00")); p1.setOperator("SaaS管理员");
        p1.setRemark("首期采购");
        quotaPurchaseRepository.save(p1);

        QuotaPurchase p2 = new QuotaPurchase();
        p2.setFactoryId(1L); p2.setQuotaType("MODEL");
        p2.setModelAmount(5000000L); p2.setUnitPrice(new BigDecimal("0.0001"));
        p2.setTotalAmount(new BigDecimal("500.00")); p2.setOperator("SaaS管理员");
        p2.setRemark("首期采购");
        quotaPurchaseRepository.save(p2);
    
        // ---- SaaS管理员账号 (admin/admin123) ----
        if (siteUserRepository.count() == 0) {
            User admin = new User();
            admin.setUsername("admin");
            admin.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy");
            admin.setRole("ADMIN");
            admin.setStatus("ACTIVE");
            siteUserRepository.save(admin);
        }

        // ---- 商家数据 ----
        if (factoryRepository.count() == 0) {
            Factory factory = new Factory();
            factory.setFactoryName("Demo眼镜商家");
            factory.setContactPerson("李厂长");
            factory.setPhone("13800001111");
            factory.setLevel("A");
            factory.setStatus("ACTIVE");
            factory = factoryRepository.save(factory);
            store.setFactoryId(factory.getId());
            storeRepository.save(store);
        }

        // ---- SaaS站点配置 ----
        if (siteRepository.count() == 0) {
            Site site = new Site();
            site.setDomain("lenscabin.com");
            site.setSiteName("LensCabin Demo");
            site.setTemplate("default");
            site.setStoreId(store.getId());
            site.setFactoryId(store.getFactoryId());
            site.setStatus("ACTIVE");
            siteRepository.save(site);
        }

        // ---- Demo试镜舱设备 ----
        if (tryonDeviceRepository.count() == 0) {
            TryonDevice device = new TryonDevice();
            device.setStoreId(store.getId());
            device.setDeviceSn("TC-DEMO001");
            device.setDeviceKey("demo-key-001");
            device.setDeviceName("Demo试镜舱");
            device.setModel("V1.0");
            device.setLocation("Demo门店入口");
            device.setStatus("OFFLINE");
            device.setQrcode("https://lenscabin.com/tryon/kiosk?sn=TC-DEMO001");
            tryonDeviceRepository.save(device);
        }}
}