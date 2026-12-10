package com.airline.ticket.user;

import com.airline.ticket.common.ApiResponse;
import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final UserService userService;
    private final VipLevelService vipLevelService;

    public UserController(UserService userService, VipLevelService vipLevelService) {
        this.userService = userService;
        this.vipLevelService = vipLevelService;
    }

    @GetMapping("/profile")
    public ApiResponse<UserVO> profile() {
        return ApiResponse.ok(userService.currentUserVO());
    }

    @PutMapping("/profile")
    public ApiResponse<UserVO> update(@RequestBody ProfileReq req) {
        return ApiResponse.ok(userService.toVO(userService.updateProfile(req.realName(), req.phone(), req.email())));
    }

    @PutMapping("/password")
    public ApiResponse<Void> password(@Validated @RequestBody PasswordReq req) {
        userService.changePassword(req.oldPassword(), req.newPassword());
        return ApiResponse.ok();
    }

    @GetMapping("/vip-levels")
    public ApiResponse<List<VipLevel>> vipLevels() {
        return ApiResponse.ok(vipLevelService.listAll());
    }

    public record ProfileReq(String realName, String phone, String email) {}
    public record PasswordReq(@NotBlank String oldPassword, @NotBlank String newPassword) {}
}
