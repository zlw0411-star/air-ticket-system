package com.airline.ticket.wallet;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * 航空钱包与不可篡改资金流水服务（融合 campus-card-system 金融账务与确定性加锁设计）。
 * 约定：所有跨模块资金+库存事务均先锁定 user_wallet，再按 flight_id 升序锁定库存，最后操作订单，防止死锁。
 */
@Service
public class WalletService {
    private static final BigDecimal MAX_SINGLE_RECHARGE = new BigDecimal("100000.00");
    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final UserWalletMapper walletMapper;
    private final WalletTransactionMapper txMapper;

    public WalletService(UserWalletMapper walletMapper, WalletTransactionMapper txMapper) {
        this.walletMapper = walletMapper;
        this.txMapper = txMapper;
    }

    @Transactional
    public UserWallet ensureWallet(Long userId) {
        UserWallet existing = walletMapper.selectById(userId);
        if (existing != null) {
            return existing;
        }
        UserWallet wallet = new UserWallet();
        wallet.setUserId(userId);
        wallet.setBalance(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        wallet.setTotalSpent(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        wallet.setVersion(0);
        try {
            walletMapper.insert(wallet);
            return wallet;
        } catch (DuplicateKeyException ignored) {
            return walletMapper.selectById(userId);
        }
    }

    @Transactional
    public UserWallet getWallet(Long userId) {
        return ensureWallet(userId);
    }

    @Transactional
    public WalletOpResult recharge(Long userId, BigDecimal amount, String remark, String operationId) {
        BigDecimal normalized = validateAmount(amount, true);
        String opId = resolveOperationId(operationId);
        WalletTransaction existing = findByOperationId(opId);
        if (existing != null) {
            if (!existing.getUserId().equals(userId)) {
                throw new BusinessException(409, "操作编号冲突");
            }
            return new WalletOpResult(walletMapper.selectById(userId), existing);
        }

        ensureWallet(userId);
        UserWallet locked = walletMapper.selectForUpdate(userId);
        // 锁内二次查重，确保高并发同 operationId 幂等返回 200 而非唯一索引 500
        WalletTransaction lockedExisting = findByOperationId(opId);
        if (lockedExisting != null) {
            if (!lockedExisting.getUserId().equals(userId)) {
                throw new BusinessException(409, "操作编号冲突");
            }
            return new WalletOpResult(locked, lockedExisting);
        }

        BigDecimal newBalance = locked.getBalance().add(normalized).setScale(2, RoundingMode.HALF_UP);
        locked.setBalance(newBalance);
        locked.setVersion(locked.getVersion() + 1);
        walletMapper.updateById(locked);

        WalletTransaction tx = new WalletTransaction();
        tx.setOperationId(opId);
        tx.setUserId(userId);
        tx.setBizType("RECHARGE");
        tx.setAmount(normalized);
        tx.setBalanceAfter(newBalance);
        tx.setRemark(StringUtils.hasText(remark) ? remark.trim() : "钱包充值");
        try {
            txMapper.insert(tx);
        } catch (DuplicateKeyException dup) {
            WalletTransaction replay = findByOperationId(opId);
            if (replay != null && replay.getUserId().equals(userId)) {
                return new WalletOpResult(walletMapper.selectById(userId), replay);
            }
            throw new BusinessException(409, "操作编号冲突");
        }

        return new WalletOpResult(locked, tx);
    }

    @Transactional
    public UserWallet debitForOrder(Long userId, Long orderId, String bizType, BigDecimal amount, String remark, String operationId) {
        BigDecimal normalized = validateAmount(amount, false);
        String opId = resolveOperationId(operationId);
        WalletTransaction existing = findByOperationId(opId);
        if (existing != null) {
            return walletMapper.selectById(userId);
        }

        ensureWallet(userId);
        UserWallet locked = walletMapper.selectForUpdate(userId);
        WalletTransaction lockedExisting = findByOperationId(opId);
        if (lockedExisting != null) {
            if (!lockedExisting.getUserId().equals(userId)) {
                throw new BusinessException(409, "操作编号冲突");
            }
            return locked;
        }
        if (locked.getBalance().compareTo(normalized) < 0) {
            throw new BusinessException(400, "航空钱包余额不足，当前余额 ¥" + locked.getBalance() + "，需支付 ¥" + normalized);
        }
        BigDecimal newBalance = locked.getBalance().subtract(normalized).setScale(2, RoundingMode.HALF_UP);
        BigDecimal newTotalSpent = locked.getTotalSpent().add(normalized).setScale(2, RoundingMode.HALF_UP);
        locked.setBalance(newBalance);
        locked.setTotalSpent(newTotalSpent);
        locked.setVersion(locked.getVersion() + 1);
        walletMapper.updateById(locked);

        WalletTransaction tx = new WalletTransaction();
        tx.setOperationId(opId);
        tx.setUserId(userId);
        tx.setOrderId(orderId);
        tx.setBizType(bizType);
        tx.setAmount(normalized);
        tx.setBalanceAfter(newBalance);
        tx.setRemark(remark);
        txMapper.insert(tx);
        return locked;
    }

    @Transactional
    public UserWallet creditForOrder(Long userId, Long orderId, String bizType, BigDecimal amount, String remark, String operationId) {
        BigDecimal normalized = validateAmount(amount, false);
        String opId = resolveOperationId(operationId);
        WalletTransaction existing = findByOperationId(opId);
        if (existing != null) {
            return walletMapper.selectById(userId);
        }

        ensureWallet(userId);
        UserWallet locked = walletMapper.selectForUpdate(userId);
        WalletTransaction lockedExisting = findByOperationId(opId);
        if (lockedExisting != null) {
            if (!lockedExisting.getUserId().equals(userId)) {
                throw new BusinessException(409, "操作编号冲突");
            }
            return locked;
        }
        BigDecimal newBalance = locked.getBalance().add(normalized).setScale(2, RoundingMode.HALF_UP);
        locked.setBalance(newBalance);
        locked.setVersion(locked.getVersion() + 1);
        walletMapper.updateById(locked);

        WalletTransaction tx = new WalletTransaction();
        tx.setOperationId(opId);
        tx.setUserId(userId);
        tx.setOrderId(orderId);
        tx.setBizType(bizType);
        tx.setAmount(normalized);
        tx.setBalanceAfter(newBalance);
        tx.setRemark(remark);
        txMapper.insert(tx);
        return locked;
    }

    public PageResult<WalletTransaction> listTransactions(Long userId, String bizType,
                                                          LocalDate startDate, LocalDate endDate,
                                                          int page, int size) {
        LambdaQueryWrapper<WalletTransaction> wrapper = buildFilter(userId, bizType, startDate, endDate);
        Page<WalletTransaction> result = txMapper.selectPage(
                new Page<>(PageResult.clampPage(page), PageResult.clampSize(size)), wrapper);
        return new PageResult<>(result.getTotal(), result.getRecords());
    }

    public String exportCsv(Long userId, String bizType, LocalDate startDate, LocalDate endDate) {
        List<WalletTransaction> list = txMapper.selectList(buildFilter(userId, bizType, startDate, endDate).last("LIMIT 5000"));
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("操作编号,业务类型,金额(元),变动后余额(元),关联订单ID,备注,时间\n");
        for (WalletTransaction tx : list) {
            sb.append(csvCell(tx.getOperationId())).append(',')
                    .append(csvCell(tx.getBizType())).append(',')
                    .append(tx.getAmount()).append(',')
                    .append(tx.getBalanceAfter()).append(',')
                    .append(tx.getOrderId() == null ? "" : tx.getOrderId()).append(',')
                    .append(csvCell(tx.getRemark())).append(',')
                    .append(tx.getCreatedAt() == null ? "" : CSV_TIME.format(tx.getCreatedAt()))
                    .append('\n');
        }
        return sb.toString();
    }

    private LambdaQueryWrapper<WalletTransaction> buildFilter(Long userId, String bizType,
                                                              LocalDate startDate, LocalDate endDate) {
        LambdaQueryWrapper<WalletTransaction> wrapper = new LambdaQueryWrapper<WalletTransaction>()
                .eq(WalletTransaction::getUserId, userId);
        if (StringUtils.hasText(bizType)) {
            wrapper.eq(WalletTransaction::getBizType, bizType.trim().toUpperCase());
        }
        if (startDate != null) {
            wrapper.ge(WalletTransaction::getCreatedAt, LocalDateTime.of(startDate, LocalTime.MIN));
        }
        if (endDate != null) {
            wrapper.le(WalletTransaction::getCreatedAt, LocalDateTime.of(endDate, LocalTime.MAX));
        }
        wrapper.orderByDesc(WalletTransaction::getCreatedAt).orderByDesc(WalletTransaction::getId);
        return wrapper;
    }

    private WalletTransaction findByOperationId(String opId) {
        return txMapper.selectOne(new LambdaQueryWrapper<WalletTransaction>()
                .eq(WalletTransaction::getOperationId, opId));
    }

    private BigDecimal validateAmount(BigDecimal amount, boolean checkRechargeCap) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("金额必须大于 0");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new BusinessException("金额最多保留两位小数");
        }
        BigDecimal normalized = amount.setScale(2, RoundingMode.HALF_UP);
        if (checkRechargeCap && normalized.compareTo(MAX_SINGLE_RECHARGE) > 0) {
            throw new BusinessException("单笔充值金额不能超过 100000.00 元");
        }
        return normalized;
    }

    private String resolveOperationId(String operationId) {
        if (!StringUtils.hasText(operationId)) {
            return UUID.randomUUID().toString();
        }
        String trimmed = operationId.trim();
        if (trimmed.length() > 36) {
            throw new BusinessException("操作编号长度不能超过 36 位");
        }
        return trimmed;
    }

    private String csvCell(String raw) {
        if (raw == null) {
            return "";
        }
        String safe = raw;
        if (!safe.isEmpty() && ("=+-@\t\r".indexOf(safe.charAt(0)) >= 0)) {
            safe = "'" + safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    public record WalletOpResult(UserWallet wallet, WalletTransaction transaction) {}
}
