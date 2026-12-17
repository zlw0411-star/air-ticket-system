package com.airline.ticket.order;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.flight.Flight;
import com.airline.ticket.flight.FlightInventory;
import com.airline.ticket.flight.FlightService;
import com.airline.ticket.flight.FlightVO;
import com.airline.ticket.idempotency.IdempotencyService;
import com.airline.ticket.security.AuthUser;
import com.airline.ticket.user.SysUser;
import com.airline.ticket.user.VipLevel;
import com.airline.ticket.user.VipLevelService;
import com.airline.ticket.wallet.UserWallet;
import com.airline.ticket.wallet.WalletService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceFusionTest {

    @Mock private OrderMapper orderMapper;
    @Mock private TicketMapper ticketMapper;
    @Mock private RefundRecordMapper refundRecordMapper;
    @Mock private RescheduleRecordMapper rescheduleRecordMapper;
    @Mock private OperationLogMapper operationLogMapper;
    @Mock private FlightService flightService;
    @Mock private WalletService walletService;
    @Mock private VipLevelService vipLevelService;
    @Mock private IdempotencyService idempotencyService;
    @Mock private ApplicationEventPublisher eventPublisher;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderMapper, ticketMapper, refundRecordMapper, rescheduleRecordMapper,
                operationLogMapper, flightService, walletService, vipLevelService,
                idempotencyService, eventPublisher, 15);
        lenient().when(idempotencyService.execute(any(), any(), any(), any(), any()))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(4)).get());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void loginAs(Long id, String username, String role) {
        SysUser sysUser = new SysUser();
        sysUser.setId(id);
        sysUser.setUsername(username);
        sysUser.setRole(role);
        sysUser.setEnabled(true);
        AuthUser authUser = new AuthUser(sysUser);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(authUser, null, authUser.getAuthorities()));
    }

    @Test
    void passengerCreateOrderAppliesVipDiscountSnapshot() {
        loginAs(2L, "user", "PASSENGER");

        Flight flight = new Flight();
        flight.setId(10L);
        flight.setStatus("SCHEDULED");
        flight.setDepartureTime(LocalDateTime.now().plusDays(2));

        FlightInventory inv = new FlightInventory();
        inv.setFlightId(10L);
        inv.setCabinType("ECONOMY");
        inv.setPrice(new BigDecimal("1000.00"));

        when(flightService.requireFlight(10L)).thenReturn(flight);
        when(flightService.requireInventory(10L, "ECONOMY")).thenReturn(inv);
        when(vipLevelService.resolveDiscountRate(2L)).thenReturn(new BigDecimal("0.90"));

        ArgumentCaptor<TicketOrder> orderCaptor = ArgumentCaptor.forClass(TicketOrder.class);
        doAnswer(i -> {
            TicketOrder o = i.getArgument(0);
            o.setId(99L);
            return 1;
        }).when(orderMapper).insert(orderCaptor.capture());

        when(orderMapper.selectById(99L)).thenAnswer(i -> orderCaptor.getValue());
        when(ticketMapper.selectList(any())).thenReturn(List.of());

        OrderService.CreateOrderReq req = new OrderService.CreateOrderReq(
                10L, "ECONOMY",
                List.of(new OrderService.PassengerReq("张三", "110101199001011234", "13900001111")),
                null, null);

        OrderService.OrderDetailVO vo = orderService.create(req, null);
        assertEquals(new BigDecimal("1000.00"), vo.order().getOriginalAmount());
        assertEquals(new BigDecimal("0.90"), vo.order().getDiscountRate());
        assertEquals(new BigDecimal("100.00"), vo.order().getDiscountAmount());
        assertEquals(new BigDecimal("900.00"), vo.order().getTotalAmount());
        verify(eventPublisher).publishEvent(any(OrderCreatedEvent.class));
    }

    @Test
    void passengerCannotBookForAnotherUser() {
        loginAs(2L, "user", "PASSENGER");
        Flight flight = new Flight();
        flight.setId(10L);
        flight.setStatus("SCHEDULED");
        flight.setDepartureTime(LocalDateTime.now().plusDays(2));
        when(flightService.requireFlight(10L)).thenReturn(flight);
        when(flightService.requireInventory(10L, "ECONOMY")).thenReturn(new FlightInventory());

        OrderService.CreateOrderReq req = new OrderService.CreateOrderReq(
                10L, "ECONOMY",
                List.of(new OrderService.PassengerReq("李四", "110101199001011234", "13900001111")),
                999L, null);

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.create(req, null));
        assertEquals(403, ex.getCode());
    }

    @Test
    void agentCanProxyBookWithVipOverrideAndRecordsAuditLog() {
        loginAs(3L, "agent", "AGENT");
        Flight flight = new Flight();
        flight.setId(10L);
        flight.setStatus("SCHEDULED");
        flight.setDepartureTime(LocalDateTime.now().plusDays(2));

        FlightInventory inv = new FlightInventory();
        inv.setFlightId(10L);
        inv.setCabinType("ECONOMY");
        inv.setPrice(new BigDecimal("800.00"));

        VipLevel gold = new VipLevel();
        gold.setCode("GOLD");
        gold.setDiscountRate(new BigDecimal("0.90"));

        when(flightService.requireFlight(10L)).thenReturn(flight);
        when(flightService.requireInventory(10L, "ECONOMY")).thenReturn(inv);
        when(vipLevelService.findByCode("GOLD")).thenReturn(gold);

        ArgumentCaptor<TicketOrder> orderCaptor = ArgumentCaptor.forClass(TicketOrder.class);
        doAnswer(i -> {
            TicketOrder o = i.getArgument(0);
            o.setId(101L);
            return 1;
        }).when(orderMapper).insert(orderCaptor.capture());
        when(orderMapper.selectById(101L)).thenAnswer(i -> orderCaptor.getValue());
        when(ticketMapper.selectList(any())).thenReturn(List.of());

        OrderService.CreateOrderReq req = new OrderService.CreateOrderReq(
                10L, "ECONOMY",
                List.of(new OrderService.PassengerReq("王五", "110101199001011234", "13900001111")),
                2L, "GOLD");

        OrderService.OrderDetailVO vo = orderService.create(req, null);
        assertEquals(2L, vo.order().getUserId());
        assertEquals(3L, vo.order().getAgentUserId());
        assertEquals(new BigDecimal("720.00"), vo.order().getTotalAmount());
        verify(operationLogMapper).insert(any(OperationLog.class));
    }

    @Test
    void payDebitsWalletAndPublishesOrderPaidEvent() {
        loginAs(2L, "user", "PASSENGER");
        TicketOrder order = new TicketOrder();
        order.setId(50L);
        order.setOrderNo("AT50");
        order.setUserId(2L);
        order.setTotalAmount(new BigDecimal("500.00"));
        order.setStatus("PENDING_PAYMENT");
        order.setPayDeadline(LocalDateTime.now().plusMinutes(10));

        Ticket ticket = new Ticket();
        ticket.setId(60L);
        ticket.setOrderId(50L);
        ticket.setFlightId(10L);
        ticket.setStatus("PENDING");

        UserWallet wallet = new UserWallet();
        wallet.setUserId(2L);
        wallet.setBalance(new BigDecimal("4500.00"));
        wallet.setTotalSpent(new BigDecimal("500.00"));

        when(orderMapper.selectById(50L)).thenReturn(order);
        when(orderMapper.markPaidIfPending(eq(50L), eq(new BigDecimal("500.00")), any(LocalDateTime.class), eq(2L)))
                .thenReturn(1);
        when(ticketMapper.selectList(any())).thenReturn(List.of(ticket));
        when(ticketMapper.compareAndSetStatus(60L, "PENDING", "ISSUED")).thenReturn(1);
        when(flightService.detail(10L)).thenReturn(new FlightVO());
        when(walletService.debitForOrder(eq(2L), eq(50L), eq("TICKET_PAY"), eq(new BigDecimal("500.00")), anyString(), anyString()))
                .thenReturn(wallet);

        OrderService.OrderDetailVO vo = orderService.pay(50L, "op-pay-50");
        assertEquals("PAID", vo.order().getStatus());
        assertEquals(2L, vo.order().getPayerUserId());
        assertEquals("ISSUED", ticket.getStatus());
        ArgumentCaptor<OrderPaidEvent> eventCaptor = ArgumentCaptor.forClass(OrderPaidEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertEquals(new BigDecimal("500.00"), eventCaptor.getValue().totalSpent());
    }

    @Test
    void agentPayDoesNotLeakAgentSpendToPassengerVipAndRefundReturnsToPayer() {
        loginAs(3L, "agent", "AGENT");
        TicketOrder order = new TicketOrder();
        order.setId(51L);
        order.setOrderNo("AT51");
        order.setUserId(2L);
        order.setAgentUserId(3L);
        order.setTotalAmount(new BigDecimal("600.00"));
        order.setPaidAmount(BigDecimal.ZERO);
        order.setStatus("PENDING_PAYMENT");
        order.setPayDeadline(LocalDateTime.now().plusMinutes(10));

        Ticket ticket = new Ticket();
        ticket.setId(61L);
        ticket.setTicketNo("TN61");
        ticket.setOrderId(51L);
        ticket.setUserId(2L);
        ticket.setFlightId(10L);
        ticket.setCabinType("ECONOMY");
        ticket.setPrice(new BigDecimal("600.00"));
        ticket.setStatus("PENDING");

        UserWallet agentWallet = new UserWallet();
        agentWallet.setUserId(3L);
        agentWallet.setBalance(new BigDecimal("19400.00"));
        agentWallet.setTotalSpent(new BigDecimal("50000.00"));

        when(orderMapper.selectById(51L)).thenReturn(order);
        when(orderMapper.markPaidIfPending(eq(51L), eq(new BigDecimal("600.00")), any(LocalDateTime.class), eq(3L)))
                .thenReturn(1);
        when(ticketMapper.selectList(any())).thenReturn(List.of(ticket));
        when(ticketMapper.compareAndSetStatus(61L, "PENDING", "ISSUED")).thenReturn(1);
        when(flightService.detail(10L)).thenReturn(new FlightVO());

        // 传入超过 36 位（48位）的合法 Idempotency-Key，验证自动折叠为 <=36 位 UUID 传给钱包
        String longIdemKey = "agent-pay-idempotency-key-1234567890-abcdef123456";
        ArgumentCaptor<String> walletOpCaptor = ArgumentCaptor.forClass(String.class);
        when(walletService.debitForOrder(eq(3L), eq(51L), eq("TICKET_PAY"), eq(new BigDecimal("600.00")), anyString(), walletOpCaptor.capture()))
                .thenReturn(agentWallet);

        orderService.pay(51L, longIdemKey);
        assertEquals(3L, order.getPayerUserId());
        assertTrue(walletOpCaptor.getValue().length() <= 36);

        ArgumentCaptor<OrderPaidEvent> eventCaptor = ArgumentCaptor.forClass(OrderPaidEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertNull(eventCaptor.getValue().totalSpent());

        // 退票时应退回到实际付款人（代理 3L）而非乘客 2L
        Flight flight = new Flight();
        flight.setId(10L);
        flight.setDepartureTime(LocalDateTime.now().plusDays(3));
        when(ticketMapper.selectById(61L)).thenReturn(ticket);
        when(flightService.requireFlight(10L)).thenReturn(flight);
        when(ticketMapper.compareAndSetStatus(61L, "ISSUED", "REFUNDED")).thenReturn(1);

        orderService.refund(61L, "refund-key-1234567890-abcdef12345678901234567890");
        verify(walletService).creditForOrder(eq(3L), eq(51L), eq("TICKET_REFUND"), eq(new BigDecimal("600.00")), anyString(), anyString());
    }

    @Test
    void concurrentPayConflictThrows409AndCancelSkipsSeatReleaseIfAlreadyChanged() {
        loginAs(2L, "user", "PASSENGER");
        TicketOrder order = new TicketOrder();
        order.setId(52L);
        order.setOrderNo("AT52");
        order.setUserId(2L);
        order.setTotalAmount(new BigDecimal("500.00"));
        order.setStatus("PENDING_PAYMENT");
        order.setPayDeadline(LocalDateTime.now().plusMinutes(10));

        UserWallet wallet = new UserWallet();
        wallet.setUserId(2L);
        wallet.setTotalSpent(new BigDecimal("500.00"));

        when(orderMapper.selectById(52L)).thenReturn(order);
        when(walletService.debitForOrder(any(), any(), any(), any(), any(), any())).thenReturn(wallet);
        when(orderMapper.markPaidIfPending(eq(52L), any(), any(), eq(2L))).thenReturn(0);

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.pay(52L, null));
        assertEquals(409, ex.getCode());

        // 超时关单 CAS 失败时不得重复释放余票
        order.setPayDeadline(LocalDateTime.now().minusMinutes(5));
        when(orderMapper.compareAndSetStatus(52L, "PENDING_PAYMENT", "CANCELLED")).thenReturn(0);
        assertFalse(orderService.cancelOrderIfPending(52L, "timeout"));
        verify(flightService, never()).releaseSeats(any(), any(), anyInt());
    }

    @Test
    void createRejectsInvalidOrCrossCabinSeat() {
        loginAs(2L, "user", "PASSENGER");
        Flight flight = new Flight();
        flight.setId(10L);
        flight.setStatus("SCHEDULED");
        flight.setDepartureTime(LocalDateTime.now().plusDays(2));

        FlightInventory inv = new FlightInventory();
        inv.setFlightId(10L);
        inv.setCabinType("ECONOMY");
        inv.setPrice(new BigDecimal("800.00"));

        when(flightService.requireFlight(10L)).thenReturn(flight);
        when(flightService.requireInventory(10L, "ECONOMY")).thenReturn(inv);
        when(vipLevelService.resolveDiscountRate(2L)).thenReturn(BigDecimal.ONE);
        when(ticketMapper.selectOccupiedSeatsForUpdate(10L)).thenReturn(List.of());

        OrderService.CreateOrderReq crossCabin = new OrderService.CreateOrderReq(
                10L, "ECONOMY",
                List.of(new OrderService.PassengerReq("张三", "110101199001011234", "13900001111", "1A")),
                null, null);
        BusinessException ex1 = assertThrows(BusinessException.class, () -> orderService.create(crossCabin, null));
        assertEquals(400, ex1.getCode());

        OrderService.CreateOrderReq malformed = new OrderService.CreateOrderReq(
                10L, "ECONOMY",
                List.of(new OrderService.PassengerReq("张三", "110101199001011234", "13900001111", "99Z")),
                null, null);
        BusinessException ex2 = assertThrows(BusinessException.class, () -> orderService.create(malformed, null));
        assertEquals(400, ex2.getCode());
    }

    @Test
    void rescheduleBlocksSameFlightCabinAndReallocatesSeatOnUpgrade() {
        loginAs(2L, "user", "PASSENGER");
        Ticket ticket = new Ticket();
        ticket.setId(70L);
        ticket.setTicketNo("TN1234567890123ABCD");
        ticket.setOrderId(50L);
        ticket.setUserId(2L);
        ticket.setFlightId(10L);
        ticket.setCabinType("ECONOMY");
        ticket.setSeatNo("6A");
        ticket.setPrice(new BigDecimal("800.00"));
        ticket.setStatus("ISSUED");

        Flight flight = new Flight();
        flight.setId(10L);
        flight.setStatus("SCHEDULED");
        flight.setDepartureTime(LocalDateTime.now().plusDays(2));

        when(ticketMapper.selectById(70L)).thenReturn(ticket);
        when(flightService.requireFlight(10L)).thenReturn(flight);

        BusinessException sameEx = assertThrows(BusinessException.class,
                () -> orderService.reschedule(70L, 10L, "ECONOMY", null));
        assertEquals(400, sameEx.getCode());

        // 升舱到 BUSINESS，且不传 Idempotency-Key，验证自动生成 <=36 位 UUID 且座位重分配为合法商务舱座位
        FlightInventory bizInv = new FlightInventory();
        bizInv.setFlightId(10L);
        bizInv.setCabinType("BUSINESS");
        bizInv.setPrice(new BigDecimal("1800.00"));

        TicketOrder order = new TicketOrder();
        order.setId(50L);
        order.setUserId(2L);
        order.setDiscountRate(BigDecimal.ONE);
        order.setPaidAmount(new BigDecimal("800.00"));

        when(flightService.requireInventory(10L, "BUSINESS")).thenReturn(bizInv);
        when(orderMapper.selectById(50L)).thenReturn(order);
        when(ticketMapper.selectOccupiedSeatsForUpdate(10L)).thenReturn(List.of("1A", "6A"));
        when(ticketMapper.compareAndSetStatus(70L, "ISSUED", "RESCHEDULED")).thenReturn(1);
        when(ticketMapper.selectList(any())).thenReturn(List.of(ticket));
        when(flightService.detail(10L)).thenReturn(new FlightVO());

        ArgumentCaptor<String> opIdCaptor = ArgumentCaptor.forClass(String.class);
        orderService.reschedule(70L, 10L, "BUSINESS", null);

        verify(walletService).debitForOrder(eq(2L), eq(50L), eq("RESCHEDULE_PAY"),
                eq(new BigDecimal("1000.00")), anyString(), opIdCaptor.capture());
        assertTrue(opIdCaptor.getValue().length() <= 36);
        assertEquals("1C", ticket.getSeatNo());
    }

    @Test
    void adminOrdersBatchLoadsTicketsAndDeduplicatesFlightLookups() {
        TicketOrder o1 = new TicketOrder();
        o1.setId(1L);
        o1.setOrderNo("AT1");
        TicketOrder o2 = new TicketOrder();
        o2.setId(2L);
        o2.setOrderNo("AT2");

        com.baomidou.mybatisplus.extension.plugins.pagination.Page<TicketOrder> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 10, 2);
        page.setRecords(List.of(o1, o2));

        Ticket t1 = new Ticket();
        t1.setId(11L);
        t1.setOrderId(1L);
        t1.setFlightId(100L);
        Ticket t2 = new Ticket();
        t2.setId(12L);
        t2.setOrderId(2L);
        t2.setFlightId(100L);

        FlightVO f100 = new FlightVO();
        f100.setId(100L);
        f100.setFlightNo("CA100");

        when(orderMapper.selectPage(any(), any())).thenReturn(page);
        when(ticketMapper.selectList(any())).thenReturn(List.of(t1, t2));
        when(flightService.detail(100L)).thenReturn(f100);

        var result = orderService.adminOrders(null, 1, 10);
        assertEquals(2, result.getRecords().size());
        assertEquals(1, result.getRecords().get(0).tickets().size());
        assertEquals(1, result.getRecords().get(1).tickets().size());
        // 仅 1 次批量 ticket IN 查询 + 1 次去重 flightService.detail 调用（无 N+1）
        verify(ticketMapper, times(1)).selectList(any());
        verify(flightService, times(1)).detail(100L);
    }

    @Test
    void statisticsDelegatesToSqlAggregationsAndFillsZeroGapDays() {
        java.time.LocalDate start = java.time.LocalDate.of(2026, 12, 10);
        java.time.LocalDate end = java.time.LocalDate.of(2026, 12, 12);

        OrderMapper.OrderSummaryStats summary = new OrderMapper.OrderSummaryStats();
        summary.setOrderCount(5L);
        summary.setRevenue(new BigDecimal("4200.50"));
        summary.setTodayOrderCount(1L);
        summary.setTodayRevenue(new BigDecimal("800.00"));

        OrderMapper.DailyTrendStat dayRow = new OrderMapper.DailyTrendStat();
        dayRow.setStatDate(java.time.LocalDate.of(2026, 12, 11));
        dayRow.setOrderCount(2L);
        dayRow.setRevenue(new BigDecimal("1600.00"));

        TicketMapper.HotRouteStat routeRow = new TicketMapper.HotRouteStat();
        routeRow.setFlightNo("MU5101");
        routeRow.setDepartureCity("上海");
        routeRow.setArrivalCity("北京");
        routeRow.setTicketCount(12L);

        when(orderMapper.selectSummaryStats(any(), any())).thenReturn(summary);
        when(orderMapper.selectDailyTrend(any(), any())).thenReturn(List.of(dayRow));
        when(ticketMapper.selectHotRoutes(5)).thenReturn(List.of(routeRow));

        var stats = orderService.statistics(start, end);
        assertEquals(5L, stats.get("orderCount"));
        assertEquals(new BigDecimal("4200.50"), stats.get("revenue"));
        @SuppressWarnings("unchecked")
        List<java.util.Map<String, Object>> trend = (List<java.util.Map<String, Object>>) stats.get("dailyTrend");
        assertEquals(3, trend.size());
        assertEquals(new BigDecimal("0.00"), trend.get(0).get("revenue"));
        assertEquals(new BigDecimal("1600.00"), trend.get(1).get("revenue"));
        assertEquals(2L, trend.get(1).get("orderCount"));

        @SuppressWarnings("unchecked")
        List<java.util.Map<String, Object>> routes = (List<java.util.Map<String, Object>>) stats.get("hotRoutes");
        assertEquals(1, routes.size());
        assertEquals("上海 → 北京", routes.get(0).get("route"));
        verify(orderMapper, never()).selectList(any());
        verify(ticketMapper, never()).selectList(any());
    }
}
