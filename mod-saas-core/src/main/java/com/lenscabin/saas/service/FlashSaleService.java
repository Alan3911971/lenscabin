package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
@Service
public class FlashSaleService {
    private final FlashSaleRepository saleRepo;
    public FlashSaleService(FlashSaleRepository saleRepo){this.saleRepo=saleRepo;}
    @Transactional
    public synchronized boolean lockStock(Long saleId, int qty){
        FlashSale s=saleRepo.findById(saleId).orElse(null);
        if(s==null||!"ACTIVE".equals(s.getStatus())) throw new IllegalArgumentException("inactive");
        if(s.getLockedStock()+qty>s.getTotalStock()) throw new IllegalArgumentException("insufficient stock");
        s.setLockedStock(s.getLockedStock()+qty); saleRepo.save(s); return true;
    }
    @Transactional
    public void confirmSale(Long saleId, int qty){
        saleRepo.findById(saleId).ifPresent(s->{s.setSoldStock(s.getSoldStock()+qty);s.setLockedStock(Math.max(0,s.getLockedStock()-qty));saleRepo.save(s);});
    }
    @Transactional
    public void releaseLock(Long saleId, int qty){
        saleRepo.findById(saleId).ifPresent(s->{s.setLockedStock(Math.max(0,s.getLockedStock()-qty));saleRepo.save(s);});
    }
}