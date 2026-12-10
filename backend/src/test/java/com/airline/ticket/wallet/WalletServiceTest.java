package com.airline.ticket.wallet;

import com.airline.ticket.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WalletServiceTest {

    @Mock
    private UserWalletMapper walletMapper;
    @Mock
    private WalletTransactionMapper txMapper;

    private WalletService walletService;

    @BeforeEach
    void setUp() {
        walletService = new WalletService(walletMapper, txMapper);
    }

    @Test
    void rechargeReplaysExistingOperationWithoutDoubleCredit() {
        WalletTransaction existingTx = new WalletTransaction();
        existingTx.setOperationId("11111111-1111-4111-8111-111111111111");
        existingTx.setUserId(2L);
        existingTx.setAmount(new BigDecimal("500.00"));
        existingTx.setBalanceAfter(new BigDecimal("1500.00"));

        UserWallet wallet = new UserWallet();
        wallet.setUserId(2L);
        wallet.setBalance(new BigDecimal("1500.00"));

        when(txMapper.selectOne(any())).thenReturn(existingTx);
        when(walletMapper.selectById(2L)).thenReturn(wallet);

        WalletService.WalletOpResult result = walletService.recharge(
                2L, new BigDecimal("500.00"), "重复充值", "11111111-1111-4111-8111-111111111111");

        assertEquals(new BigDecimal("1500.00"), result.wallet().getBalance());
        verify(walletMapper, never()).updateById(any(UserWallet.class));
        verify(txMapper, never()).insert(any(WalletTransaction.class));
    }

    @Test
    void rechargeRejectsInvalidAmounts() {
        assertThrows(BusinessException.class, () -> walletService.recharge(2L, new BigDecimal("0"), "zero", null));
        assertThrows(BusinessException.class, () -> walletService.recharge(2L, new BigDecimal("-10.00"), "neg", null));
        assertThrows(BusinessException.class, () -> walletService.recharge(2L, new BigDecimal("10.123"), "scale", null));
        assertThrows(BusinessException.class, () -> walletService.recharge(2L, new BigDecimal("200000.00"), "cap", null));
    }

    @Test
    void debitFailsWhenBalanceInsufficient() {
        UserWallet wallet = new UserWallet();
        wallet.setUserId(2L);
        wallet.setBalance(new BigDecimal("100.00"));
        wallet.setTotalSpent(BigDecimal.ZERO);
        wallet.setVersion(0);

        when(txMapper.selectOne(any())).thenReturn(null);
        when(walletMapper.selectById(2L)).thenReturn(wallet);
        when(walletMapper.selectForUpdate(2L)).thenReturn(wallet);

        BusinessException ex = assertThrows(BusinessException.class, () ->
                walletService.debitForOrder(2L, 10L, "TICKET_PAY", new BigDecimal("680.00"), "购票", "op-1"));
        assertTrue(ex.getMessage().contains("余额不足"));
        verify(walletMapper, never()).updateById(any(UserWallet.class));
    }

    @Test
    void exportCsvProtectsAgainstFormulaInjection() {
        WalletTransaction tx = new WalletTransaction();
        tx.setOperationId("op-csv-1");
        tx.setBizType("RECHARGE");
        tx.setAmount(new BigDecimal("100.00"));
        tx.setBalanceAfter(new BigDecimal("100.00"));
        tx.setRemark("=CMD|'/C calc'!A0");
        tx.setCreatedAt(LocalDateTime.of(2026, 12, 10, 12, 0));

        when(txMapper.selectList(any())).thenReturn(List.of(tx));

        String csv = walletService.exportCsv(2L, null, null, null);
        assertTrue(csv.contains("\"'=CMD|'/C calc'!A0\""));
    }
}
