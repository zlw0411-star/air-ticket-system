package com.airline.ticket.user;

/**
 * 用户安全状态变更领域事件（修改资料、修改密码、启用/禁用账号），
 * 由 security 模块监听执行令牌吊销或用户缓存失效，解除 user -> security 反向依赖。
 */
public record UserSecurityChangedEvent(Long userId, boolean revokeAllTokens) {}
