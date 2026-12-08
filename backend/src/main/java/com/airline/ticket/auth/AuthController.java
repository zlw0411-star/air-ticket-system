package com.airline.ticket.auth;

import com.airline.ticket.common.ApiResponse;
import com.airline.ticket.ratelimit.RateLimit;
import com.airline.ticket.security.JwtService;
import com.airline.ticket.security.TokenBlacklistService;
import com.airline.ticket.user.UserService;
import com.airline.ticket.user.UserVO;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Date;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final UserService userService;
    private final JwtService jwtService;
    private final TokenBlacklistService tokenBlacklistService;

    public AuthController(AuthService authService,
                          UserService userService,
                          JwtService jwtService,
                          TokenBlacklistService tokenBlacklistService) {
        this.authService = authService;
        this.userService = userService;
        this.jwtService = jwtService;
        this.tokenBlacklistService = tokenBlacklistService;
    }

    @PostMapping("/register")
    @RateLimit(scene = "register", keyType = RateLimit.KeyType.IP, windowSeconds = 60, maxRequests = 5)
    public ApiResponse<Map<String, Object>> register(@Validated @RequestBody RegisterBody body) {
        return ApiResponse.ok(authService.register(new AuthService.RegisterReq(
                body.username(), body.password(), body.realName(), body.idCard(), body.phone(), body.email())));
    }

    @PostMapping("/login")
    @RateLimit(scene = "login", keyType = RateLimit.KeyType.IP, windowSeconds = 60, maxRequests = 10)
    public ApiResponse<Map<String, Object>> login(@Validated @RequestBody LoginBody body) {
        return ApiResponse.ok(authService.login(new AuthService.LoginReq(body.username(), body.password())));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            try {
                Claims claims = jwtService.parse(header.substring(7));
                Date expiration = claims.getExpiration();
                long remainingMillis = expiration == null ? 0L : expiration.getTime() - System.currentTimeMillis();
                tokenBlacklistService.blacklistToken(claims.getId(), remainingMillis);
            } catch (Exception ignored) {
                // Invalid or already-expired token does not need blacklisting
            }
        }
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<UserVO> me(Authentication authentication) {
        if (authentication == null) {
            return ApiResponse.fail(401, "未登录");
        }
        return ApiResponse.ok(UserVO.from(userService.currentUser()));
    }

    public record RegisterBody(
            @NotBlank String username,
            @NotBlank String password,
            @NotBlank String realName,
            String idCard,
            String phone,
            String email) {}

    public record LoginBody(@NotBlank String username, @NotBlank String password) {}
}
