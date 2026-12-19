package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.*;
import java.math.BigDecimal;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InventoryServiceTest {
    @Mock StoreFrameInventoryRepository invRepo;
    @Mock StoreInventoryLogRepository logRepo;
    @InjectMocks InventoryService service;
    @BeforeEach void setup(){MockitoAnnotations.openMocks(this);}
    @Test void purchaseIn_newItem_createsInventory(){
        when(invRepo.findByStoreIdAndFrameId(1L,5L)).thenReturn(Optional.empty());
        when(invRepo.save(any())).thenAnswer(i->i.getArgument(0));
        when(logRepo.save(any())).thenAnswer(i->i.getArgument(0));
        service.purchaseIn(1L,5L,10,"SupplierA",BigDecimal.valueOf(50));
        verify(invRepo).save(argThat(inv->((StoreFrameInventory)inv).getQuantity()==10));
        verify(logRepo).save(argThat(log->((StoreInventoryLog)log).getOperationType().equals("INBOUND")));
    }
    @Test void salesOut_reducesQuantity(){
        StoreFrameInventory inv=new StoreFrameInventory();inv.setQuantity(20);
        when(invRepo.findByStoreIdAndFrameId(1L,5L)).thenReturn(Optional.of(inv));
        when(invRepo.save(any())).thenAnswer(i->i.getArgument(0));
        when(logRepo.save(any())).thenAnswer(i->i.getArgument(0));
        service.salesOut(1L,5L,3);
        assertEquals(17,inv.getQuantity());
    }
}