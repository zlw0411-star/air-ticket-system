package com.airline.ticket.security;

import com.airline.ticket.user.UserSecurityChangedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 监听 user 模块发布的安全状态变更事件，执行即时踢下线（撤销用户所有旧 JWT）或清理用户认证缓存。
 */
@Component
public class UserSecurityEventListener {

    private final TokenBlacklistService tokenBlacklistService;
    private final JwtService jwtService;

    public UserSecurityEventListener(TokenBlacklistService tokenBlacklistService, JwtService jwtService) {
        this.tokenBlacklistService = tokenBlacklistService;
        this.jwtService = jwtService;
    }

    @EventListener
    public void onUserSecurityChanged(UserSecurityChangedEvent event) {
        if (event == null || event.userId() == null) {
            return;
        }
        if (event.revokeAllTokens()) {
            tokenBlacklistService.revokeAllUserTokens(event.userId(), jwtService.getExpireMillis());
        } else {
            tokenBlacklistService.evictUserCache(event.userId());
        }
    }
}
