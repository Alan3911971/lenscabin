package com.lenscabin.admin.task;

import com.lenscabin.admin.service.StoreNotificationService;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 取镜逾期提醒定时任务 (PH1-20 §1.4)
 * 每天 10:00 扫描 ARRIVED 且到店超 7 天订单 → 二次通知。
 * 幂等: 距上次通知 < 24h 不重复发送 (arriveNotifyAt 去重, 避免每日重复轰炸)。
 * 2026-08-01 重建: 此前 PickupOverdueTask/StorePickupOverdueTask 两个重复实现均被清理,
 * 导致 §1.4 逾期提醒无调度入口, 本类为唯一 @Scheduled 逾期任务。
 */
@Component
public class PickupOverdueTask {

    private static final Logger log = LoggerFactory.getLogger(PickupOverdueTask.class);

    private final SpectacleOrderRepository orderRepo;
    private final StoreNotificationService notificationService;

    public PickupOverdueTask(SpectacleOrderRepository orderRepo,
                             StoreNotificationService notificationService) {
        this.orderRepo = orderRepo;
        this.notificationService = notificationService;
    }

    @Scheduled(cron = "0 0 10 * * *")
    public void scanOverdue() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(7);
        LocalDateTime notifyThreshold = LocalDateTime.now().minusHours(24);
        int notified = 0;
        for (SpectacleOrder o : orderRepo.findAll()) {
            if (!"ARRIVED".equals(o.getStatus())) continue;
            if (o.getArrivedAt() == null || !o.getArrivedAt().isBefore(cutoff)) continue;
            // 距上次通知不足 24h 跳过(避免每日重复轰炸)
            if (o.getArriveNotifyAt() != null && o.getArriveNotifyAt().isAfter(notifyThreshold)) continue;
            try {
                notificationService.sendPickupOverdueNotify(o);
                o.setArriveNotifyAt(LocalDateTime.now());
                orderRepo.save(o);
                notified++;
            } catch (Exception e) {
                log.warn("[PH1-20] 逾期通知失败 orderId={}: {}", o.getId(), e.getMessage());
            }
        }
        if (notified > 0) {
            log.info("[PH1-20] 取镜逾期提醒完成, 本次通知 {} 单", notified);
        }
    }
}
