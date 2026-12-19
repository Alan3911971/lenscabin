package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SiteBalance;
import com.lenscabin.common.entity.AiCallLog;
import com.lenscabin.common.repository.SiteBalanceRepository;
import com.lenscabin.common.repository.AiCallLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class BalanceService {

    private final SiteBalanceRepository balanceRepository;
    private final AiCallLogRepository aiCallLogRepository;

    public BalanceService(SiteBalanceRepository balanceRepository,
                          AiCallLogRepository aiCallLogRepository) {
        this.balanceRepository = balanceRepository;
        this.aiCallLogRepository = aiCallLogRepository;
    }

    @Transactional
    public boolean deduct(Long siteId, BigDecimal amount, String remark) {
        SiteBalance balance = balanceRepository.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点余额记录不存在"));

        if (balance.getBalance().compareTo(amount) < 0) {
            return false; // 余额不足
        }

        balance.setBalance(balance.getBalance().subtract(amount));
        balance.setTotalConsumed(balance.getTotalConsumed().add(amount));
        balance.setUpdatedAt(LocalDateTime.now());
        balanceRepository.save(balance);
        return true;
    }

    @Transactional
    public void recharge(Long siteId, BigDecimal amount) {
        SiteBalance balance = balanceRepository.findBySiteId(siteId)
                .orElseGet(() -> {
                    SiteBalance newBalance = new SiteBalance();
                    newBalance.setSiteId(siteId);
                    newBalance.setBalance(BigDecimal.ZERO);
                    newBalance.setTotalRecharged(BigDecimal.ZERO);
                    newBalance.setTotalConsumed(BigDecimal.ZERO);
                    return balanceRepository.save(newBalance);
                });

        balance.setBalance(balance.getBalance().add(amount));
        balance.setTotalRecharged(balance.getTotalRecharged().add(amount));
        balance.setUpdatedAt(LocalDateTime.now());
        balanceRepository.save(balance);
    }

    public BigDecimal getBalance(Long siteId) {
        return balanceRepository.findBySiteId(siteId)
                .map(SiteBalance::getBalance)
                .orElse(BigDecimal.ZERO);
    }

    @Transactional
    public AiCallLog logAiCall(Long siteId, String modelName, String callType,
                                BigDecimal cost, String requestBody, String responseBody) {
        AiCallLog log = new AiCallLog();
        log.setSiteId(siteId);
        log.setModelName(modelName);
        log.setCallType(callType);
        log.setCost(cost);
        log.setRequestBody(requestBody);
        log.setResponseBody(responseBody);
        log.setCreatedAt(LocalDateTime.now());
        return aiCallLogRepository.save(log);
    }
}
