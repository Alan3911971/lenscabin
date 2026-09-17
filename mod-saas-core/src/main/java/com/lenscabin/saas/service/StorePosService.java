package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class StorePosService {

    private final StoreRepository storeRepository;
    private final StoreMemberRepository memberRepository;
    private final MerchantProductRepository frameRepository;
    private final LensProductRepository lensProductRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final SpectacleOrderRepository orderRepository;
    private final StoreFrameInventoryRepository inventoryRepository;

    public StorePosService(StoreRepository storeRepository,
                           StoreMemberRepository memberRepository,
                           MerchantProductRepository frameRepository,
                           LensProductRepository lensProductRepository,
                           PrescriptionRepository prescriptionRepository,
                           SpectacleOrderRepository orderRepository,
                           StoreFrameInventoryRepository inventoryRepository) {
        this.storeRepository = storeRepository;
        this.memberRepository = memberRepository;
        this.frameRepository = frameRepository;
        this.lensProductRepository = lensProductRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.orderRepository = orderRepository;
        this.inventoryRepository = inventoryRepository;
    }

    /** List orders for a store */
    public List<SpectacleOrder> getOrders(Long storeId) {
        return orderRepository.findByStoreIdOrderByCreatedAtDesc(storeId);
    }

    /** Get frames available for a factory (商品表 FRAME) */
    public List<MerchantProduct> getFrames(Long factoryId) {
        return frameRepository.findByFactoryIdAndStatus(factoryId, "ACTIVE");
    }

    /** Get lenses available for a factory */
    public List<LensProduct> getLenses(Long factoryId) {
        return lensProductRepository.findByFactoryId(factoryId);
    }

    /** Get store members */
    public List<StoreMember> getMembers(Long storeId) {
        return memberRepository.findByStoreId(storeId);
    }

    /** Get order detail with prescription */
    public SpectacleOrder getOrderDetail(Long id) {
        return orderRepository.findById(id).orElse(null);
    }

    /** Get prescription for an order */
    public Prescription getPrescription(Long prescriptionId) {
        if (prescriptionId == null) return null;
        return prescriptionRepository.findById(prescriptionId).orElse(null);
    }

    /**
     * Create a spectacle order with prescription, inventory deduction.
     */
    @Transactional
    public SpectacleOrder createOrder(Long storeId, Long factoryId, Long staffUserId, String staffName,
                                       Long memberId, String consumerName, String consumerPhone,
                                       Long frameId, Long lensId,
                                       BigDecimal framePrice, BigDecimal lensPrice, BigDecimal processingFee,
                                       String paymentMethod, String urgent, String notes,
                                       PrescriptionData presData) {
        // 1. Get frame/lens info
        MerchantProduct frame = frameRepository.findById(frameId).orElse(null);
        LensProduct lens = lensProductRepository.findById(lensId).orElse(null);

        // 2. Save prescription if provided
        Prescription pres = null;
        if (presData != null && presData.hasData()) {
            pres = new Prescription();
            pres.setStoreId(storeId);
            pres.setMemberId(memberId);
            pres.setMemberName(consumerName);
            pres.setMemberPhone(consumerPhone);
            pres.setSphRight(presData.sphRight);
            pres.setSphLeft(presData.sphLeft);
            pres.setCylRight(presData.cylRight);
            pres.setCylLeft(presData.cylLeft);
            pres.setAxisRight(presData.axisRight);
            pres.setAxisLeft(presData.axisLeft);
            pres.setPdTotal(presData.pdTotal);
            pres.setPdRight(presData.pdRight);
            pres.setPdLeft(presData.pdLeft);
            pres.setPhRight(presData.phRight);
            pres.setPhLeft(presData.phLeft);
            pres.setAddRight(presData.addRight);
            pres.setAddLeft(presData.addLeft);
            pres.setStaffName(staffName);
            prescriptionRepository.save(pres);
        }

        // 3. Generate order number
        String orderNo = "LC" + DateTimeFormatter.ofPattern("yyyyMMddHHmmss").format(LocalDateTime.now())
                         + String.format("%04d", new Random().nextInt(10000));

        // 4. Calculate price
        BigDecimal fp = framePrice != null ? framePrice : (frame != null ? frame.getRetailPrice() : BigDecimal.ZERO);
        BigDecimal lp = lensPrice != null ? lensPrice : (lens != null ? lens.getRetailPrice() : BigDecimal.ZERO);
        BigDecimal total = fp.add(lp).add(processingFee != null ? processingFee : BigDecimal.ZERO);

        // 5. Save spectacle order
        SpectacleOrder order = new SpectacleOrder();
        order.setOrderNo(orderNo);
        order.setStoreId(storeId);
        order.setMemberId(memberId);
        order.setConsumerName(consumerName);
        order.setConsumerPhone(consumerPhone);
        order.setFrameId(frameId);
        order.setFrameName(frame != null ? frame.getName() : "");
        order.setLensId(lensId);
        order.setLensName(lens != null ? lens.getName() : "");
        order.setPrescriptionId(pres != null ? pres.getId() : null);
        order.setFramePrice(fp);
        order.setLensPrice(lp);
        order.setProcessingFee(processingFee);
        order.setTotalAmount(total);
        order.setStatus("PENDING");
        order.setPaymentMethod(paymentMethod);
        order.setUrgent(urgent != null ? urgent : "NORMAL");
        order.setStaffId(staffUserId);
        order.setStaffName(staffName);
        order.setNotes(notes);
        if (order.getPickupCode() == null || order.getPickupCode().isBlank()) {
            order.setPickupCode(generatePickupCode());
        }
        order.setSubmittedAt(LocalDateTime.now());
        orderRepository.save(order);

        // 6. Deduct inventory
        if (frame != null) {
            var invOpt = inventoryRepository.findByStoreIdAndFrameId(storeId, frameId);
            if (invOpt.isPresent()) {
                var inv = invOpt.get();
                inv.setQuantity(inv.getQuantity() - 1);
                inventoryRepository.save(inv);
            }
        }

        return order;
    }

    /** Generate a unique 6-digit pickup code */
    public String generatePickupCode() {
        String code;
        int attempts = 0;
        do {
            int num = ThreadLocalRandom.current().nextInt(100000, 999999);
            code = String.valueOf(num);
            attempts++;
        } while (orderRepository.findByPickupCode(code).isPresent() && attempts < 100);
        return code;
    }

    /** Prescription data transfer object */
    public static class PrescriptionData {
        public BigDecimal sphRight, sphLeft;
        public BigDecimal cylRight, cylLeft;
        public Integer axisRight, axisLeft;
        public Integer pdTotal, pdRight, pdLeft;
        public Integer phRight, phLeft;
        public BigDecimal addRight, addLeft;

        public boolean hasData() {
            return sphRight != null || sphLeft != null ||
                   cylRight != null || cylLeft != null ||
                   axisRight != null || axisLeft != null ||
                   pdTotal != null || pdRight != null || pdLeft != null;
        }
    }
}
