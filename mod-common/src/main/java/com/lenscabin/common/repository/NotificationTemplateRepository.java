package com.lenscabin.common.repository;

import com.lenscabin.common.entity.NotificationTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

/**
 * 通知模板 (PH1-21) — lc_notification_template
 */
public interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, Long> {

    Optional<NotificationTemplate> findByCode(String code);

    List<NotificationTemplate> findAllByOrderByTypeAscIdAsc();
}
