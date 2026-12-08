package com.airline.ticket.user;

import java.time.LocalDateTime;

public record UserVO(
        Long id,
        String username,
        String realName,
        String idCard,
        String phone,
        String email,
        String role,
        Boolean enabled,
        LocalDateTime createdAt
) {
    public static UserVO from(SysUser user) {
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
                user.getEnabled(),
                user.getCreatedAt()
        );
    }
}
