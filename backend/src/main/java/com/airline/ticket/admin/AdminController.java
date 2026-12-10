package com.airline.ticket.admin;

import com.airline.ticket.common.ApiResponse;
import com.airline.ticket.common.PageResult;
import com.airline.ticket.flight.FlightService;
import com.airline.ticket.flight.FlightVO;
import com.airline.ticket.order.OrderService;
import com.airline.ticket.user.UserService;
import com.airline.ticket.user.UserVO;
import com.airline.ticket.user.VipLevel;
import com.airline.ticket.user.VipLevelService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final UserService userService;
    private final VipLevelService vipLevelService;
    private final FlightService flightService;
    private final OrderService orderService;

    public AdminController(UserService userService,
                           VipLevelService vipLevelService,
                           FlightService flightService,
                           OrderService orderService) {
        this.userService = userService;
        this.vipLevelService = vipLevelService;
        this.flightService = flightService;
        this.orderService = orderService;
    }

    @GetMapping("/users")
    public ApiResponse<PageResult<UserVO>> users(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(userService.adminListVO(keyword, page, size));
    }

    @PutMapping("/users/{id}/status")
    public ApiResponse<Void> userStatus(@PathVariable Long id, @RequestBody StatusReq req) {
        userService.updateStatus(id, req.enabled());
        return ApiResponse.ok();
    }

    @PutMapping("/users/{id}/vip")
    public ApiResponse<Void> assignVip(@PathVariable Long id, @RequestBody AssignVipReq req) {
        vipLevelService.assignToUser(id, req.vipLevelId());
        return ApiResponse.ok();
    }

    @GetMapping("/vip-levels")
    public ApiResponse<List<VipLevel>> vipLevels() {
        return ApiResponse.ok(vipLevelService.listAll());
    }

    @PostMapping("/vip-levels")
    public ApiResponse<VipLevel> createVipLevel(@RequestBody VipLevelService.VipSaveReq req) {
        return ApiResponse.ok(vipLevelService.save(req));
    }

    @PutMapping("/vip-levels/{id}")
    public ApiResponse<VipLevel> updateVipLevel(@PathVariable Long id, @RequestBody VipLevelService.VipSaveReq req) {
        return ApiResponse.ok(vipLevelService.update(id, req));
    }

    @GetMapping("/flights")
    public ApiResponse<PageResult<FlightVO>> flights(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(flightService.adminList(page, size));
    }

    @PostMapping("/flights")
    public ApiResponse<FlightVO> createFlight(@RequestBody FlightService.FlightSaveReq req) {
        return ApiResponse.ok(flightService.create(req));
    }

    @PutMapping("/flights/{id}")
    public ApiResponse<FlightVO> updateFlight(@PathVariable Long id, @RequestBody FlightService.FlightSaveReq req) {
        return ApiResponse.ok(flightService.update(id, req));
    }

    @PutMapping("/flights/{id}/status")
    public ApiResponse<Void> flightStatus(@PathVariable Long id, @RequestBody FlightStatusReq req) {
        flightService.updateStatus(id, req.status());
        return ApiResponse.ok();
    }

    @GetMapping("/orders")
    public ApiResponse<PageResult<OrderService.OrderDetailVO>> orders(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(orderService.adminOrders(status, page, size));
    }

    @GetMapping("/statistics")
    public ApiResponse<Map<String, Object>> statistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(orderService.statistics(startDate, endDate));
    }

    public record StatusReq(Boolean enabled) {}
    public record AssignVipReq(Long vipLevelId) {}
    public record FlightStatusReq(String status) {}
}
