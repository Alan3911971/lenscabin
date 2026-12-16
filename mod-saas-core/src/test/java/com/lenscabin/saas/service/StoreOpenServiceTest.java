package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreApply;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.StoreApplyRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * StoreOpenService 单元测试（2026-12-16）。
 *
 * <p>背景：小程序端「知遇会员免审批、提交即建档」的文案早就写好了，但后端
 * {@code /api/store/apply} 只写一条 PENDING 记录等人点「开通」——断点在这里。
 * 本次把建店逻辑下沉到 mod-saas-core 的 StoreOpenService，API 侧与后台侧共用同一份。</p>
 *
 * <p>锁死的红线：
 * <ol>
 *   <li>新店必须是二级店（store_type=SUPPLY）——与既有 MerchantScope 的二级店口径一致；</li>
 *   <li>新店统一挂默认商家（商家—门店这一层）；</li>
 *   <li>已 OPENED 的申请不重复建店（幂等）；</li>
 *   <li>编号必须防撞车：库里已存在的编号要跳过；</li>
 *   <li>店主账号 = 门店编号，密码只写库不外泄。</li>
 * </ol>
 */
class StoreOpenServiceTest {

    private StoreRepository storeRepo;
    private StoreStaffRepository staffRepo;
    private StoreApplyRepository applyRepo;
    private StoreQrcodeService qrcodeService;
    private AiCreditService aiCreditService;
    private EntityManager em;
    private StoreOpenService service;

    @BeforeEach
    void setUp() {
        storeRepo = mock(StoreRepository.class);
        staffRepo = mock(StoreStaffRepository.class);
        applyRepo = mock(StoreApplyRepository.class);
        qrcodeService = mock(StoreQrcodeService.class);
        aiCreditService = mock(AiCreditService.class);
        em = mock(EntityManager.class);
        service = new StoreOpenService(storeRepo, staffRepo, applyRepo, qrcodeService, aiCreditService, em);

        // 编号查询：max(store_code) 返回 866 → 下一个应为 867
        // 生产代码是 em.createNativeQuery(...).setParameter(...).executeUpdate() 链式调用，
        // mock 必须让 setParameter 返回 query 自身，否则链式调用 NPE。
        jakarta.persistence.Query q = mock(jakarta.persistence.Query.class);
        when(q.getSingleResult()).thenReturn(866L);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.executeUpdate()).thenReturn(1);
        when(em.createNativeQuery(anyString())).thenReturn(q);

        // 生产 JPA save 会回填自增主键；mock 需模拟，否则后续 gift(store.getId(), ...) 拿到 null
        AtomicLong nextId = new AtomicLong(900L);
        when(storeRepo.save(any(Store.class))).thenAnswer(inv -> {
            Store s = inv.getArgument(0);
            if (s.getId() == null) s.setId(nextId.getAndIncrement());
            return s;
        });
    }

    private StoreApply newApply(Long id, String status) {
        StoreApply a = new StoreApply();
        a.setId(id);
        a.setRealName("张三");
        a.setPhone("13800138000");
        a.setUserId(1001L);
        a.setStatus(status);
        a.setCreatedAt(LocalDateTime.now());
        return a;
    }

    @Test
    void open_shouldCreateSecondTierStoreUnderDefaultFactory() throws Exception {
        StoreApply apply = newApply(1L, "PENDING");
        when(applyRepo.findById(1L)).thenReturn(Optional.of(apply));
        when(storeRepo.findByStoreCode("867")).thenReturn(Optional.empty());
        when(qrcodeService.generateByStoreCode("867")).thenReturn("https://lenscabin.com/uploads/storecode/store-867.png");

        StoreOpenService.OpenResult r = service.open(apply);

        assertTrue(r.opened, "PENDING 申请应开通成功");
        assertEquals("867", r.storeCode);

        ArgumentCaptor<Store> cap = ArgumentCaptor.forClass(Store.class);
        verify(storeRepo).save(cap.capture());
        Store created = cap.getValue();
        // 二级店：与既有 MerchantScope 口径一致（SELF=母店，SUPPLY=二级店）
        assertEquals("SUPPLY", created.getStoreType(), "个人申请开出来的必须是二级店");
        assertEquals(StoreOpenService.DEFAULT_FACTORY_ID, created.getFactoryId(),
                "二级店统一挂默认商家（商家—门店这一层）");
        assertEquals("867", created.getStoreCode());
        assertEquals("ACTIVE", created.getStatus());
    }

    @Test
    void open_shouldCreateOwnerAccountWithStoreCodeAsUsername() throws Exception {
        StoreApply apply = newApply(2L, "PENDING");
        when(applyRepo.findById(2L)).thenReturn(Optional.of(apply));
        when(storeRepo.findByStoreCode("867")).thenReturn(Optional.empty());

        service.open(apply);

        ArgumentCaptor<StoreStaff> cap = ArgumentCaptor.forClass(StoreStaff.class);
        verify(staffRepo).save(cap.capture());
        StoreStaff staff = cap.getValue();
        assertEquals("867", staff.getUsername(), "店主账号就是门店编号");
        assertEquals("OWNER", staff.getRole());
        assertEquals("ACTIVE", staff.getStatus());
        assertNotNull(staff.getPassword());
        assertNotEquals(staff.getPassword(), "123321", "密码必须随机生成，不能用出厂固定值");
    }

    @Test
    void open_shouldSkipExistingStoreCode() throws Exception {
        // 867 已被占用 → 应顺延到 868
        StoreApply apply = newApply(3L, "PENDING");
        when(applyRepo.findById(3L)).thenReturn(Optional.of(apply));
        when(storeRepo.findByStoreCode("867")).thenReturn(Optional.of(new Store()));
        when(storeRepo.findByStoreCode("868")).thenReturn(Optional.empty());

        StoreOpenService.OpenResult r = service.open(apply);

        assertEquals("868", r.storeCode, "编号撞车要顺延，不能重复发号");
    }

    @Test
    void open_alreadyOpened_shouldNotCreateAgain() {
        StoreApply apply = newApply(4L, "OPENED");
        apply.setStoreCode("866");
        apply.setStaffUsername("866");
        apply.setStoreId(4L);
        when(applyRepo.findById(4L)).thenReturn(Optional.of(apply));

        StoreOpenService.OpenResult r = service.open(apply);

        assertFalse(r.opened, "已开通过的申请不得重复建店");
        assertEquals("866", r.storeCode);
        verify(storeRepo, never()).save(any(Store.class));
        verify(staffRepo, never()).save(any(StoreStaff.class));
    }

    @Test
    void open_shouldGiftCreditsAndSetApplyOpened() throws Exception {
        StoreApply apply = newApply(5L, "PENDING");
        when(applyRepo.findById(5L)).thenReturn(Optional.of(apply));
        when(storeRepo.findByStoreCode("867")).thenReturn(Optional.empty());

        service.open(apply);

        // 新店必须有积分账户，否则 ModelRouterService 会因余额不足直接拒绝 AI 调用
        verify(aiCreditService).gift(anyLong(), eq(50), anyString());
        assertEquals("OPENED", apply.getStatus());
        assertEquals("867", apply.getStoreCode());
        assertNotNull(apply.getOpenedAt());
        verify(applyRepo).save(apply);
    }

    @Test
    void open_qrcodeFailure_shouldStillSucceed() throws Exception {
        StoreApply apply = newApply(6L, "PENDING");
        when(applyRepo.findById(6L)).thenReturn(Optional.of(apply));
        when(storeRepo.findByStoreCode("867")).thenReturn(Optional.empty());
        when(qrcodeService.generateByStoreCode(anyString()))
                .thenThrow(new IllegalStateException("门店未配置小程序 AppID/AppSecret"));

        StoreOpenService.OpenResult r = service.open(apply);

        assertTrue(r.opened, "小程序码生成失败不影响开店成功");
        assertNull(r.qrcodeUrl);
        assertNotNull(apply.getRemark());
        assertTrue(apply.getRemark().contains("工厂店码生成失败"));
    }
}
