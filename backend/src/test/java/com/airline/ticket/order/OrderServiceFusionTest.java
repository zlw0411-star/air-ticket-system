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
        when(ticketMapper.selectList(any())).thenReturn(List.of(ticket));
        when(flightService.detail(10L)).thenReturn(new FlightVO());
        when(walletService.debitForOrder(eq(2L), eq(50L), eq("TICKET_PAY"), eq(new BigDecimal("500.00")), anyString(), anyString()))
                .thenReturn(wallet);

        OrderService.OrderDetailVO vo = orderService.pay(50L, "op-pay-50");
        assertEquals("PAID", vo.order().getStatus());
        assertEquals("ISSUED", ticket.getStatus());
        verify(eventPublisher).publishEvent(any(OrderPaidEvent.class));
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
        when(ticketMapper.selectList(any())).thenReturn(List.of(ticket));
        when(flightService.detail(10L)).thenReturn(new FlightVO());

        ArgumentCaptor<String> opIdCaptor = ArgumentCaptor.forClass(String.class);
        orderService.reschedule(70L, 10L, "BUSINESS", null);

        verify(walletService).debitForOrder(eq(2L), eq(50L), eq("RESCHEDULE_PAY"),
                eq(new BigDecimal("1000.00")), anyString(), opIdCaptor.capture());
        assertTrue(opIdCaptor.getValue().length() <= 36);
        assertEquals("1C", ticket.getSeatNo());
    }
}
