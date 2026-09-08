package com.lenscabin.admin.service;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreNotification;
import com.lenscabin.common.entity.StoreRepairOrder;
import com.lenscabin.common.repository.StoreNotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 门店通知中心占位服务 (PH1-20 §1.1 / §2)。
 * 一期: 站内信写入 lc_store_notification (通知中心页可见)。
 * 短信/微信渠道未接入(PH1-17 通知中心渠道 + P1-8 支付), 需真实推送时在 sendXxx 内扩展。
 */
@Service
public class StoreNotificationService {

    private static final Logger log = LoggerFactory.getLogger(StoreNotificationService.class);

    private final StoreNotificationRepository notifyRepo;

    public StoreNotificationService(StoreNotificationRepository notifyRepo) {
        this.notifyRepo = notifyRepo;
    }

    /** 取镜到货通知: 状态进入 ARRIVED 时触发 */
    public void sendPickupNotify(SpectacleOrder o) {
        StoreNotification n = new StoreNotification();
        n.setStoreId(o.getStoreId());
        n.setNotifyType("ORDER");
        n.setTitle("配镜到货可取");
        n.setContent("订单 " + o.getOrderNo() + " 已到店，取镜码: "
                + (o.getPickupCode() != null ? o.getPickupCode() : "请到店生成")
                + "，请于 30 天内到店取镜。门店地址以预约单为准。");
        n.setTargetUrl("/admin/store/pickup");
        n.setTargetUser("店长/店员");
        notifyRepo.save(n);
        log.info("[PH1-20] 到货通知已写入站内信: orderNo={}, storeId={}", o.getOrderNo(), o.getStoreId());
    }

    /** 逾期未取二次通知: ARRIVED 超 7 天 */
    public void sendPickupOverdueNotify(SpectacleOrder o) {
        StoreNotification n = new StoreNotification();
        n.setStoreId(o.getStoreId());
        n.setNotifyType("ORDER");
        n.setTitle("取镜逾期提醒");
        n.setContent("订单 " + o.getOrderNo() + "（" + o.getConsumerName() + "）已到店超过 7 天仍未取镜，请及时联系顾客到店取镜。");
        n.setTargetUrl("/admin/store/pickup");
        n.setTargetUser("店长/店员");
        notifyRepo.save(n);
        log.info("[PH1-20] 逾期提醒已写入站内信: orderNo={}", o.getOrderNo());
    }

    /** 维修完成取件通知: DONE 时触发 */
    public void sendRepairNotify(StoreRepairOrder r) {
        StoreNotification n = new StoreNotification();
        n.setStoreId(r.getStoreId());
        n.setNotifyType("REPAIR");
        n.setTitle("维修完成可取件");
        n.setContent("维修单 " + r.getRepairNo() + "（" + r.getConsumerName() + "）已完成，请及时到店取件。");
        n.setTargetUrl("/admin/store/repair");
        n.setTargetUser("店长/店员");
        notifyRepo.save(n);
        log.info("[PH1-20] 维修取件通知已写入站内信: repairNo={}", r.getRepairNo());
    }
}
