package com.lenscabin.saas.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class SiteBalanceDTO {
    private Long siteId;
    private String siteName;
    private BigDecimal balance;
    private BigDecimal totalRecharged;
    private BigDecimal totalConsumed;
    private LocalDateTime updatedAt;

    public SiteBalanceDTO() {}
    public SiteBalanceDTO(Long siteId, String siteName, BigDecimal balance,
                          BigDecimal totalRecharged, BigDecimal totalConsumed,
                          LocalDateTime updatedAt) {
        this.siteId = siteId;
        this.siteName = siteName;
        this.balance = balance;
        this.totalRecharged = totalRecharged;
        this.totalConsumed = totalConsumed;
        this.updatedAt = updatedAt;
    }

    public Long getSiteId() { return siteId; }
    public void setSiteId(Long siteId) { this.siteId = siteId; }
    public String getSiteName() { return siteName; }
    public void setSiteName(String siteName) { this.siteName = siteName; }
    public BigDecimal getBalance() { return balance; }
    public void setBalance(BigDecimal balance) { this.balance = balance; }
    public BigDecimal getTotalRecharged() { return totalRecharged; }
    public void setTotalRecharged(BigDecimal totalRecharged) { this.totalRecharged = totalRecharged; }
    public BigDecimal getTotalConsumed() { return totalConsumed; }
    public void setTotalConsumed(BigDecimal totalConsumed) { this.totalConsumed = totalConsumed; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
