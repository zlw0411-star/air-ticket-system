package com.airline.ticket.wallet;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("user_wallet")
public class UserWallet {
    @TableId
    private Long userId;
    private BigDecimal balance;
    private BigDecimal totalSpent;
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
