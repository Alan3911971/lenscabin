package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.*;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BlindBoxServiceTest {
    @Mock BlindBoxRepository blindBoxRepo;
    @Mock BlindBoxPrizeRepository prizeRepo;
    @Mock BlindBoxRecordRepository recordRepo;
    @Mock MemberWalletRepository walletRepo;
    @InjectMocks BlindBoxService service;
    @BeforeEach void setup(){MockitoAnnotations.openMocks(this);}
    @Test void openBox_activeBox_success(){
        BlindBox box=new BlindBox();box.setId(1L);box.setStatus("ACTIVE");
        BlindBoxPrize prize=new BlindBoxPrize();prize.setId(1L);prize.setBlindBoxId(1L);prize.setPrizeType("DISCOUNT");prize.setPrizeName("8折");prize.setDiscountRate(BigDecimal.valueOf(0.8));prize.setProbability(BigDecimal.ONE);prize.setStatus("ACTIVE");
        when(blindBoxRepo.findById(1L)).thenReturn(Optional.of(box));
        when(prizeRepo.findByBlindBoxIdAndStatus(1L,"ACTIVE")).thenReturn(List.of(prize));
        when(recordRepo.save(any())).thenAnswer(i->i.getArgument(0));
        BlindBoxRecord r=service.openBox(1L,10L,1L);
        assertNotNull(r);assertEquals("CLAIMED",r.getStatus());
    }
    @Test void calcDiscount_freeOrder_returnsFull(){
        BlindBoxRecord r=new BlindBoxRecord();r.setPrizeType("FREE_ORDER");r.setStatus("CLAIMED");
        assertEquals(BigDecimal.valueOf(100),service.calcDiscount(r,BigDecimal.valueOf(100)));
    }
}