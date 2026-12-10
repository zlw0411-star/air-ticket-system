package com.airline.ticket.security;

import com.airline.ticket.user.SysUser;
import com.airline.ticket.user.UserMapper;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserMapper userMapper;
    private final TokenBlacklistService tokenBlacklistService;

    public JwtAuthenticationFilter(JwtService jwtService,
                                   UserMapper userMapper,
                                   TokenBlacklistService tokenBlacklistService) {
        this.jwtService = jwtService;
        this.userMapper = userMapper;
        this.tokenBlacklistService = tokenBlacklistService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            try {
                Claims claims = jwtService.parse(header.substring(7));
                Long userId = Long.valueOf(claims.getSubject());
                Long iatMs = claims.get("iat_ms", Long.class);
                java.util.Date effectiveIssuedAt = iatMs != null ? new java.util.Date(iatMs) : claims.getIssuedAt();
                if (tokenBlacklistService.isBlacklisted(claims.getId())
                        || tokenBlacklistService.isRevokedBefore(userId, effectiveIssuedAt)) {
                    SecurityContextHolder.clearContext();
                    filterChain.doFilter(request, response);
                    return;
                }
                SysUser user = tokenBlacklistService.getCachedUser(userId);
                if (user == null) {
                    user = userMapper.selectById(userId);
                    if (user != null) {
                        tokenBlacklistService.cacheUser(user);
                    }
                }
                if (user != null && Boolean.TRUE.equals(user.getEnabled())) {
                    AuthUser authUser = new AuthUser(user);
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(authUser, null, authUser.getAuthorities());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } else {
                    SecurityContextHolder.clearContext();
                }
            } catch (Exception e) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
