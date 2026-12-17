package com.airline.ticket.wallet;

import com.airline.ticket.common.ApiResponse;
import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.airline.ticket.ratelimit.RateLimit;
import com.airline.ticket.security.AuthUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/wallet")
public class WalletController {
    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping
    public ApiResponse<UserWallet> myWallet() {
        return ApiResponse.ok(walletService.getWallet(currentUserId()));
    }

    @PostMapping("/recharge")
    @RateLimit(scene = "wallet_recharge", keyType = RateLimit.KeyType.USER, windowSeconds = 60, maxRequests = 10)
    public ApiResponse<WalletService.WalletOpResult> recharge(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody RechargeReq req) {
        if (req == null) {
            throw new BusinessException(400, "充值请求不能为空");
        }
        String opId = req.operationId() != null && !req.operationId().isBlank() ? req.operationId() : idempotencyKey;
        return ApiResponse.ok(walletService.recharge(currentUserId(), req.amount(), req.remark(), opId));
    }

    @GetMapping("/transactions")
    public ApiResponse<PageResult<WalletTransaction>> transactions(
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(walletService.listTransactions(currentUserId(), bizType, startDate, endDate, page, size));
    }

    @GetMapping(value = "/transactions/export", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        String csv = walletService.exportCsv(currentUserId(), bizType, startDate, endDate);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"wallet-transactions.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    private Long currentUserId() {
        return ((AuthUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal()).getId();
    }

    public record RechargeReq(BigDecimal amount, String remark, String operationId) {}
}
