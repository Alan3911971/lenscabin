package com.lenscabin.merchant.dto.fission;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 知遇会员·入会会员列表项（merchant 端，对接 FissionMember + StoreMember） */
public class FissionMemberListItem {
    public Long memberId;
    public String name;
    public String phone;
    public String planName;
    public LocalDateTime joinedAt;
    public Integer directCount;
    public Integer teamCount;
    public BigDecimal balance;
    public Boolean dividendUnlocked;
    public BigDecimal totalEarned;
}
