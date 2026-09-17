package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
@Service
public class InventoryService {
    private final StoreFrameInventoryRepository invRepo; private final StoreInventoryLogRepository logRepo;
    private final PurchaseOrderRepository purchaseRepo; private final TransferOrderRepository transferRepo;
    private final StocktakeRepository stocktakeRepo; private final MerchantProductRepository frameRepo;
    public InventoryService(StoreFrameInventoryRepository invRepo, StoreInventoryLogRepository logRepo,
                            PurchaseOrderRepository purchaseRepo, TransferOrderRepository transferRepo,
                            StocktakeRepository stocktakeRepo, MerchantProductRepository frameRepo){
        this.invRepo=invRepo;this.logRepo=logRepo;this.purchaseRepo=purchaseRepo;
        this.transferRepo=transferRepo;this.stocktakeRepo=stocktakeRepo;this.frameRepo=frameRepo;
    }
    @Transactional
    public void purchaseIn(Long storeId, Long frameId, int quantity, String supplierName, BigDecimal unitPrice){
        Optional<StoreFrameInventory> opt=invRepo.findByStoreIdAndFrameId(storeId,frameId);
        if(opt.isPresent()){StoreFrameInventory inv=opt.get();inv.setQuantity(inv.getQuantity()+quantity);invRepo.save(inv);}
        else{StoreFrameInventory inv=new StoreFrameInventory();inv.setStoreId(storeId);inv.setFrameId(frameId);inv.setQuantity(quantity);invRepo.save(inv);}
        StoreInventoryLog log=new StoreInventoryLog();log.setStoreId(storeId);log.setFrameId(frameId);log.setOperationType("INBOUND");log.setQuantity(quantity);log.setRemark("采购入库: "+supplierName);logRepo.save(log);
    }
    @Transactional
    public void salesOut(Long storeId, Long frameId, int quantity){
        invRepo.findByStoreIdAndFrameId(storeId,frameId).ifPresent(inv->{inv.setQuantity(Math.max(0,inv.getQuantity()-quantity));invRepo.save(inv);});
        StoreInventoryLog log=new StoreInventoryLog();log.setStoreId(storeId);log.setFrameId(frameId);log.setOperationType("OUTBOUND");log.setQuantity(-quantity);logRepo.save(log);
    }
    @Transactional
    public void transferIn(Long storeId, Long frameId, int quantity, Long fromStoreId){
        purchaseIn(storeId,frameId,quantity,"调拨自门店"+fromStoreId,null);
    }
    @Transactional
    public void transferOut(Long storeId, Long frameId, int quantity, Long toStoreId){
        salesOut(storeId,frameId,quantity);
    }
    @Transactional
    public void stocktakeAdjust(Long storeId, Long frameId, int systemQty, int actualQty){
        int diff=actualQty-systemQty;
        if(diff!=0){
            invRepo.findByStoreIdAndFrameId(storeId,frameId).ifPresent(inv->{inv.setQuantity(actualQty);invRepo.save(inv);});
            StoreInventoryLog log=new StoreInventoryLog();log.setStoreId(storeId);log.setFrameId(frameId);log.setOperationType("STOCKTAKE");log.setQuantity(diff);log.setRemark("盘点调整");logRepo.save(log);
        }
    }
    public List<Map<String,Object>> getLowStockAlert(Long storeId,int threshold){
        List<Map<String,Object>> alerts=new ArrayList<>();
        for(StoreFrameInventory inv:invRepo.findByStoreId(storeId)){
            if(inv.getQuantity()<=threshold){
                Map<String,Object> a=new HashMap<>();a.put("inventory",inv);
                frameRepo.findById(inv.getFrameId()).ifPresent(f->a.put("frame",f));
                alerts.add(a);
            }
        }
        return alerts;
    }
}