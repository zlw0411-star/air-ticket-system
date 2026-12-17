package com.airline.ticket.admin;

import com.airline.ticket.common.ApiResponse;
import com.airline.ticket.common.PageResult;
import com.airline.ticket.user.UserService;
import com.airline.ticket.user.UserVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 值机员 / 票务代理（AGENT）专属接口：支持检索乘客信息以便代客订票。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentController {
    private final UserService userService;

    public AgentController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/passengers")
    public ApiResponse<PageResult<UserVO>> searchPassengers(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(userService.passengerListVO(keyword, page, size));
    }
}
