package com.airline.ticket.user;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record UserVO(
        Long id,
        String username,
        String realName,
        String idCard,
        String phone,
        String email,
        String role,
        Long vipLevelId,
        String vipCode,
        String vipName,
        BigDecimal discountRate,
        Boolean enabled,
        LocalDateTime createdAt
) {
    public static UserVO from(SysUser user) {
        return from(user, null);
    }

    public static UserVO from(SysUser user, VipLevel vipLevel) {
        if (user == null) {
            return null;
        }
        return new UserVO(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getIdCard(),
                user.getPhone(),
                user.getEmail(),
                user.getRole(),
                user.getVipLevelId(),
                vipLevel != null ? vipLevel.getCode() : "NORMAL",
                vipLevel != null ? vipLevel.getName() : "普通会员",
                vipLevel != null ? vipLevel.getDiscountRate() : new BigDecimal("1.00"),
                user.getEnabled(),
                user.getCreatedAt()
        );
    }
}
