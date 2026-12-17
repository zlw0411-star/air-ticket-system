package com.airline.ticket.order;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.airline.ticket.flight.Flight;
import com.airline.ticket.flight.FlightInventory;
import com.airline.ticket.flight.FlightService;
import com.airline.ticket.flight.FlightVO;
import com.airline.ticket.idempotency.IdempotencyService;
import com.airline.ticket.security.AuthUser;
import com.airline.ticket.user.VipLevel;
import com.airline.ticket.user.VipLevelService;
import com.airline.ticket.wallet.UserWallet;
import com.airline.ticket.wallet.WalletService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class OrderService {
    private static final Pattern ID_CARD_PATTERN = Pattern.compile("^[0-9]{17}[0-9Xx]$");

    private final OrderMapper orderMapper;
    private final TicketMapper ticketMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final RescheduleRecordMapper rescheduleRecordMapper;
    private final OperationLogMapper operationLogMapper;
    private final FlightService flightService;
    private final WalletService walletService;
    private final VipLevelService vipLevelService;
    private final IdempotencyService idempotencyService;
    private final ApplicationEventPublisher eventPublisher;
    private final int payTimeoutMinutes;
    private final PlatformTransactionManager transactionManager;

    public OrderService(OrderMapper orderMapper,
                        TicketMapper ticketMapper,
                        RefundRecordMapper refundRecordMapper,
                        RescheduleRecordMapper rescheduleRecordMapper,
                        OperationLogMapper operationLogMapper,
                        FlightService flightService,
                        WalletService walletService,
                        VipLevelService vipLevelService,
                        IdempotencyService idempotencyService,
                        ApplicationEventPublisher eventPublisher,
                        int payTimeoutMinutes) {
        this(orderMapper, ticketMapper, refundRecordMapper, rescheduleRecordMapper, operationLogMapper,
                flightService, walletService, vipLevelService, idempotencyService, eventPublisher,
                payTimeoutMinutes, null);
    }

    @Autowired
    public OrderService(OrderMapper orderMapper,
                        TicketMapper ticketMapper,
                        RefundRecordMapper refundRecordMapper,
                        RescheduleRecordMapper rescheduleRecordMapper,
                        OperationLogMapper operationLogMapper,
                        FlightService flightService,
                        WalletService walletService,
                        VipLevelService vipLevelService,
                        IdempotencyService idempotencyService,
                        ApplicationEventPublisher eventPublisher,
                        @Value("${app.order.pay-timeout-minutes}") int payTimeoutMinutes,
                        PlatformTransactionManager transactionManager) {
        this.orderMapper = orderMapper;
        this.ticketMapper = ticketMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.rescheduleRecordMapper = rescheduleRecordMapper;
        this.operationLogMapper = operationLogMapper;
        this.flightService = flightService;
        this.walletService = walletService;
        this.vipLevelService = vipLevelService;
        this.idempotencyService = idempotencyService;
        this.eventPublisher = eventPublisher;
        this.payTimeoutMinutes = payTimeoutMinutes;
        this.transactionManager = transactionManager;
    }

    @Transactional
    public OrderDetailVO create(CreateOrderReq req, String operationId) {
        AuthUser operator = currentUser();
        return idempotencyService.execute(operator.getId(), "ORDER_CREATE", operationId, OrderDetailVO.class,
                () -> doCreate(req, operator));
    }

    @Transactional
    public OrderDetailVO create(CreateOrderReq req) {
        return create(req, null);
    }

    private OrderDetailVO doCreate(CreateOrderReq req, AuthUser operator) {
        if (req == null || req.passengers() == null || req.passengers().isEmpty()) {
            throw new BusinessException("至少填写一名乘机人");
        }
        if (req.passengers().size() > 5) {
            throw new BusinessException("单次最多购买 5 张机票");
        }
        for (PassengerReq passenger : req.passengers()) {
            if (passenger == null || passenger.name() == null || passenger.name().trim().isEmpty()) {
                throw new BusinessException("乘机人姓名不能为空");
            }
            if (passenger.idCard() == null || !ID_CARD_PATTERN.matcher(passenger.idCard()).matches()) {
                throw new BusinessException("乘机人身份证号必须为18位有效格式");
            }
        }
        Flight flight = flightService.requireFlight(req.flightId());
        if (!"SCHEDULED".equals(flight.getStatus())) {
            throw new BusinessException("该航班不可购票");
        }
        if (flight.getDepartureTime().isBefore(LocalDateTime.now())) {
            throw new BusinessException("航班已起飞，无法购票");
        }
        String cabin = normalizeCabin(req.cabinType());
        FlightInventory inventory = flightService.requireInventory(req.flightId(), cabin);

        boolean isStaff = isAgentOrAdmin(operator);
        Long ownerUserId = operator.getId();
        Long agentUserId = null;
        if (req.targetUserId() != null && !req.targetUserId().equals(operator.getId())) {
            if (!isStaff) {
                throw new BusinessException(403, "仅值机代理或管理员可代客订票");
            }
            ownerUserId = req.targetUserId();
            agentUserId = operator.getId();
        } else if ("AGENT".equals(operator.getRole())) {
            agentUserId = operator.getId();
        }

        BigDecimal discountRate;
        if (isStaff && StringUtils.hasText(req.vipCode())) {
            VipLevel overrideVip = vipLevelService.findByCode(req.vipCode());
            discountRate = overrideVip.getDiscountRate();
        } else {
            discountRate = vipLevelService.resolveDiscountRate(ownerUserId);
        }

        flightService.lockSeats(req.flightId(), cabin, req.passengers().size());

        BigDecimal originalTotal = inventory.getPrice()
                .multiply(BigDecimal.valueOf(req.passengers().size()))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal discountedUnit = inventory.getPrice()
                .multiply(discountRate)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal finalTotal = discountedUnit
                .multiply(BigDecimal.valueOf(req.passengers().size()))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal discountAmount = originalTotal.subtract(finalTotal).max(BigDecimal.ZERO);

        TicketOrder order = new TicketOrder();
        order.setOrderNo(nextNo("AT"));
        order.setUserId(ownerUserId);
        order.setAgentUserId(agentUserId);
        order.setOriginalAmount(originalTotal);
        order.setDiscountRate(discountRate);
        order.setDiscountAmount(discountAmount);
        order.setTotalAmount(finalTotal);
        order.setPaidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        order.setStatus(OrderStateMachine.PENDING_PAYMENT.name());
        order.setPayDeadline(LocalDateTime.now().plusMinutes(payTimeoutMinutes));
        orderMapper.insert(order);

        List<String> dbOccupied = ticketMapper.selectOccupiedSeatsForUpdate(flight.getId());
        java.util.Set<String> occupied = new java.util.HashSet<>(dbOccupied != null ? dbOccupied : List.of());
        for (PassengerReq passenger : req.passengers()) {
            String assignedSeat = resolveSeat(passenger.seatNo(), cabin, occupied);
            occupied.add(assignedSeat);
            Ticket ticket = new Ticket();
            ticket.setTicketNo(nextNo("TN"));
            ticket.setOrderId(order.getId());
            ticket.setUserId(ownerUserId);
            ticket.setFlightId(flight.getId());
            ticket.setPassengerName(passenger.name().trim());
            ticket.setPassengerIdNo(passenger.idCard().trim());
            ticket.setPassengerPhone(passenger.phone());
            ticket.setCabinType(cabin);
            ticket.setSeatNo(assignedSeat);
            ticket.setPrice(discountedUnit);
            ticket.setStatus(TicketStateMachine.PENDING.name());
            ticketMapper.insert(ticket);
        }

        if (agentUserId != null) {
            recordAudit(agentUserId, "AGENT_CREATE_ORDER",
                    "代理代订订单 " + order.getOrderNo() + "，归属用户ID=" + ownerUserId + "，折扣=" + discountRate);
        }
        eventPublisher.publishEvent(new OrderCreatedEvent(order.getId(), order.getOrderNo(), ownerUserId, order.getPayDeadline()));
        return detail(order.getId());
    }

    @Transactional
    public OrderDetailVO pay(Long orderId, String operationId) {
        AuthUser operator = currentUser();
        return idempotencyService.execute(operator.getId(), "ORDER_PAY_" + orderId, operationId, OrderDetailVO.class,
                () -> doPay(orderId, operator, operationId));
    }

    @Transactional
    public OrderDetailVO pay(Long orderId) {
        return pay(orderId, null);
    }

    private OrderDetailVO doPay(Long orderId, AuthUser operator, String operationId) {
        TicketOrder order = requireOperableOrder(orderId, operator);
        OrderStateMachine.requireTransition(order.getStatus(), OrderStateMachine.PAID, "当前订单不可支付");
        if (order.getPayDeadline() != null && order.getPayDeadline().isBefore(LocalDateTime.now())) {
            // 在独立 REQUIRES_NEW 事务中提交关单与余票释放，避免随后抛出 BusinessException 触发外层回滚
            cancelExpiredOrderInNewTx(order);
            throw new BusinessException("订单已超时，请重新下单");
        }

        // 确定性加锁顺序：先锁钱包扣款，再通过原子条件更新抢占订单与机票状态，并发冲突时整笔回滚
        Long payerUserId = "AGENT".equals(operator.getRole()) && !order.getUserId().equals(operator.getId())
                ? operator.getId()
                : order.getUserId();
        String walletOpId = toWalletOperationId("PAY:" + order.getId(), operationId, "PAY-" + order.getOrderNo());
        UserWallet wallet = walletService.debitForOrder(
                payerUserId, order.getId(), "TICKET_PAY", order.getTotalAmount(),
                "支付机票订单 " + order.getOrderNo(), walletOpId);

        LocalDateTime paidAt = LocalDateTime.now();
        int updated = orderMapper.markPaidIfPending(order.getId(), order.getTotalAmount(), paidAt, payerUserId);
        if (updated == 0) {
            throw new BusinessException(409, "订单状态已变更，请勿重复支付");
        }
        order.setStatus(OrderStateMachine.PAID.name());
        order.setPaidAmount(order.getTotalAmount());
        order.setPaidAt(paidAt);
        order.setPayerUserId(payerUserId);

        List<Ticket> tickets = ticketsOf(orderId);
        for (Ticket ticket : tickets) {
            TicketStateMachine.requireTransition(ticket.getStatus(), TicketStateMachine.ISSUED, "机票状态不可出票");
            if (ticketMapper.compareAndSetStatus(ticket.getId(), ticket.getStatus(), TicketStateMachine.ISSUED.name()) == 0) {
                throw new BusinessException(409, "机票状态已变更，无法出票");
            }
            ticket.setStatus(TicketStateMachine.ISSUED.name());
        }

        // 仅乘客本人支付时使用其钱包累计消费评估 VIP 自动晋级，避免将代理钱包累计消费误算给乘客
        BigDecimal vipTotalSpent = payerUserId.equals(order.getUserId()) ? wallet.getTotalSpent() : null;
        eventPublisher.publishEvent(new OrderPaidEvent(
                order.getId(), order.getOrderNo(), order.getUserId(), order.getPaidAmount(), vipTotalSpent));
        return detail(orderId);
    }

    @Transactional
    public OrderDetailVO cancel(Long orderId, String operationId) {
        AuthUser operator = currentUser();
        return idempotencyService.execute(operator.getId(), "ORDER_CANCEL_" + orderId, operationId, OrderDetailVO.class,
                () -> {
                    TicketOrder order = requireOperableOrder(orderId, operator);
                    OrderStateMachine.requireTransition(order.getStatus(), OrderStateMachine.CANCELLED, "仅待支付订单可取消");
                    if (!cancelInternal(order, "用户取消")) {
                        throw new BusinessException(409, "订单状态已变更，无法取消");
                    }
                    return detail(orderId);
                });
    }

    @Transactional
    public OrderDetailVO cancel(Long orderId) {
        return cancel(orderId, null);
    }

    @Transactional
    public OrderDetailVO refund(Long ticketId, String operationId) {
        AuthUser operator = currentUser();
        return idempotencyService.execute(operator.getId(), "TICKET_REFUND_" + ticketId, operationId, OrderDetailVO.class,
                () -> doRefund(ticketId, operator, operationId));
    }

    @Transactional
    public OrderDetailVO refund(Long ticketId) {
        return refund(ticketId, null);
    }

    private OrderDetailVO doRefund(Long ticketId, AuthUser operator, String operationId) {
        Ticket ticket = requireOperableTicket(ticketId, operator);
        String previousStatus = ticket.getStatus();
        TicketStateMachine.requireTransition(previousStatus, TicketStateMachine.REFUNDED, "当前机票不可退票");
        Flight flight = flightService.requireFlight(ticket.getFlightId());
        if (flight.getDepartureTime().isBefore(LocalDateTime.now())) {
            throw new BusinessException("航班已起飞，无法退票");
        }
        BigDecimal refundAmount = calcRefund(ticket.getPrice(), flight.getDepartureTime());

        TicketOrder order = orderMapper.selectById(ticket.getOrderId());
        Long refundTargetUserId = (order != null && order.getPayerUserId() != null)
                ? order.getPayerUserId()
                : ticket.getUserId();

        // 确定性加锁顺序：先锁钱包退回资金，再释放航班库存，最后原子条件更新机票状态（冲突则整笔回滚）
        String walletOpId = toWalletOperationId("REF:" + ticket.getId(), operationId, "REF-" + ticket.getTicketNo());
        walletService.creditForOrder(refundTargetUserId, ticket.getOrderId(), "TICKET_REFUND", refundAmount,
                "机票退票退款 " + ticket.getTicketNo(), walletOpId);

        flightService.releaseSeats(ticket.getFlightId(), ticket.getCabinType(), 1);
        if (ticketMapper.compareAndSetStatus(ticket.getId(), previousStatus, TicketStateMachine.REFUNDED.name()) == 0) {
            throw new BusinessException(409, "机票状态已变更，请勿重复退票");
        }
        ticket.setStatus(TicketStateMachine.REFUNDED.name());

        RefundRecord record = new RefundRecord();
        record.setTicketId(ticket.getId());
        record.setOrderId(ticket.getOrderId());
        record.setRefundAmount(refundAmount);
        record.setReason(isAgentOrAdmin(operator) ? "代理/管理员协助退票" : "乘客申请退票");
        refundRecordMapper.insert(record);

        if (order != null) {
            order.setPaidAmount(order.getPaidAmount().subtract(refundAmount).max(BigDecimal.ZERO));
            orderMapper.updateById(order);
        }
        refreshOrderAfterTicketChange(ticket.getOrderId());

        if (isAgentOrAdmin(operator) && !ticket.getUserId().equals(operator.getId())) {
            recordAudit(operator.getId(), "STAFF_REFUND_TICKET",
                    "协助退票 " + ticket.getTicketNo() + "，退款金额=" + refundAmount);
        }
        return detail(ticket.getOrderId());
    }

    @Transactional
    public OrderDetailVO reschedule(Long ticketId, Long targetFlightId, String cabinType, String operationId) {
        AuthUser operator = currentUser();
        return idempotencyService.execute(operator.getId(), "TICKET_RESCHEDULE_" + ticketId, operationId, OrderDetailVO.class,
                () -> doReschedule(ticketId, targetFlightId, cabinType, operator, operationId));
    }

    @Transactional
    public OrderDetailVO reschedule(Long ticketId, Long targetFlightId, String cabinType) {
        return reschedule(ticketId, targetFlightId, cabinType, null);
    }

    private OrderDetailVO doReschedule(Long ticketId, Long targetFlightId, String cabinType,
                                       AuthUser operator, String operationId) {
        Ticket ticket = requireOperableTicket(ticketId, operator);
        String previousStatus = ticket.getStatus();
        TicketStateMachine.requireTransition(previousStatus, TicketStateMachine.RESCHEDULED, "当前机票不可改签");
        Flight oldFlight = flightService.requireFlight(ticket.getFlightId());
        if (Duration.between(LocalDateTime.now(), oldFlight.getDepartureTime()).toMinutes() < 120) {
            throw new BusinessException("起飞前 2 小时内不可改签");
        }
        Flight newFlight = flightService.requireFlight(targetFlightId);
        if (!"SCHEDULED".equals(newFlight.getStatus())) {
            throw new BusinessException("目标航班不可改签");
        }
        if (newFlight.getDepartureTime().isBefore(LocalDateTime.now())) {
            throw new BusinessException("目标航班已起飞");
        }
        String newCabin = normalizeCabin(cabinType);
        if (targetFlightId.equals(ticket.getFlightId()) && newCabin.equals(ticket.getCabinType())) {
            throw new BusinessException(400, "不能改签到相同的航班与舱位");
        }
        FlightInventory newInventory = flightService.requireInventory(targetFlightId, newCabin);

        TicketOrder order = orderMapper.selectById(ticket.getOrderId());
        BigDecimal discountRate = order.getDiscountRate() != null ? order.getDiscountRate() : BigDecimal.ONE;
        BigDecimal newTicketPrice = newInventory.getPrice().multiply(discountRate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal diff = newTicketPrice.subtract(ticket.getPrice());

        // 1. 先锁钱包处理差价（补差或退差），兼容最长 64 位 Idempotency-Key 映射为确定性 36 位 UUID
        String walletOpId = toWalletOperationId("RESCH:" + ticket.getId(), operationId, UUID.randomUUID().toString());
        Long walletUserId = order.getPayerUserId() != null ? order.getPayerUserId() : ticket.getUserId();
        if (diff.compareTo(BigDecimal.ZERO) > 0) {
            walletService.debitForOrder(walletUserId, order.getId(), "RESCHEDULE_PAY", diff,
                    "改签补差价 " + ticket.getTicketNo(), walletOpId);
        } else if (diff.compareTo(BigDecimal.ZERO) < 0) {
            walletService.creditForOrder(walletUserId, order.getId(), "RESCHEDULE_REFUND", diff.abs(),
                    "改签退差价 " + ticket.getTicketNo(), walletOpId);
        }

        // 2. 按 flightId 升序锁定/变更两班航班库存，杜绝交叉改签死锁
        Long fromFlightId = ticket.getFlightId();
        String fromCabin = ticket.getCabinType();
        if (fromFlightId < targetFlightId) {
            flightService.releaseSeats(fromFlightId, fromCabin, 1);
            flightService.lockSeats(targetFlightId, newCabin, 1);
        } else {
            flightService.lockSeats(targetFlightId, newCabin, 1);
            flightService.releaseSeats(fromFlightId, fromCabin, 1);
        }

        // 3. 记录改签流水并更新机票与订单
        RescheduleRecord record = new RescheduleRecord();
        record.setTicketId(ticket.getId());
        record.setFromFlightId(fromFlightId);
        record.setToFlightId(targetFlightId);
        record.setFromCabin(fromCabin);
        record.setToCabin(newCabin);
        record.setPriceDiff(diff);
        rescheduleRecordMapper.insert(record);

        if (ticket.getOriginalFlightId() == null) {
            ticket.setOriginalFlightId(fromFlightId);
        }
        // 为目标航班与新舱位重新分配不冲突的合法物理座位
        List<String> targetDbOccupied = ticketMapper.selectOccupiedSeatsForUpdate(targetFlightId);
        java.util.Set<String> targetOccupied = new java.util.HashSet<>(targetDbOccupied != null ? targetDbOccupied : List.of());
        if (targetFlightId.equals(fromFlightId) && ticket.getSeatNo() != null) {
            targetOccupied.remove(ticket.getSeatNo());
        }
        String newSeat = resolveSeat(null, newCabin, targetOccupied);

        if (ticketMapper.compareAndSetStatus(ticket.getId(), previousStatus, TicketStateMachine.RESCHEDULED.name()) == 0) {
            throw new BusinessException(409, "机票状态已变更，无法改签");
        }
        ticket.setFlightId(targetFlightId);
        ticket.setCabinType(newCabin);
        ticket.setSeatNo(newSeat);
        ticket.setPrice(newTicketPrice);
        ticket.setStatus(TicketStateMachine.RESCHEDULED.name());
        ticketMapper.updateById(ticket);

        List<Ticket> tickets = ticketsOf(order.getId());
        BigDecimal total = tickets.stream().map(Ticket::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        order.setTotalAmount(total);
        order.setPaidAmount(order.getPaidAmount().add(diff).max(BigDecimal.ZERO));
        orderMapper.updateById(order);

        if (isAgentOrAdmin(operator) && !ticket.getUserId().equals(operator.getId())) {
            recordAudit(operator.getId(), "STAFF_RESCHEDULE_TICKET",
                    "协助改签 " + ticket.getTicketNo() + " -> 航班ID=" + targetFlightId + "，差价=" + diff);
        }
        return detail(order.getId());
    }

    public PageResult<OrderDetailVO> myOrders(int page, int size) {
        AuthUser authUser = currentUser();
        LambdaQueryWrapper<TicketOrder> wrapper = new LambdaQueryWrapper<>();
        if ("AGENT".equals(authUser.getRole())) {
            wrapper.eq(TicketOrder::getUserId, authUser.getId())
                    .or().eq(TicketOrder::getAgentUserId, authUser.getId());
        } else {
            wrapper.eq(TicketOrder::getUserId, authUser.getId());
        }
        wrapper.orderByDesc(TicketOrder::getCreatedAt);
        Page<TicketOrder> result = orderMapper.selectPage(
                new Page<>(PageResult.clampPage(page), PageResult.clampSize(size)), wrapper);
        return new PageResult<>(result.getTotal(), assembleOrderDetails(result.getRecords()));
    }

    public OrderDetailVO detail(Long orderId) {
        TicketOrder order = requireOperableOrder(orderId, currentUser());
        return assembleOrderDetails(List.of(order)).get(0);
    }

    public PageResult<OrderDetailVO> adminOrders(String status, int page, int size) {
        LambdaQueryWrapper<TicketOrder> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(status)) {
            wrapper.eq(TicketOrder::getStatus, status);
        }
        wrapper.orderByDesc(TicketOrder::getCreatedAt);
        Page<TicketOrder> result = orderMapper.selectPage(
                new Page<>(PageResult.clampPage(page), PageResult.clampSize(size)), wrapper);
        return new PageResult<>(result.getTotal(), assembleOrderDetails(result.getRecords()));
    }

    /**
     * 批量组装订单与机票详情：一次 IN 查询加载当页所有机票，并对航班 ID 去重查询，消除列表 N+1 查询。
     */
    private List<OrderDetailVO> assembleOrderDetails(List<TicketOrder> orders) {
        if (orders == null || orders.isEmpty()) {
            return List.of();
        }
        List<Long> orderIds = orders.stream().map(TicketOrder::getId).toList();
        List<Ticket> allTickets = ticketMapper.selectList(
                new LambdaQueryWrapper<Ticket>().in(Ticket::getOrderId, orderIds));
        Map<Long, List<Ticket>> ticketsByOrder = allTickets.stream()
                .collect(Collectors.groupingBy(Ticket::getOrderId));
        Map<Long, FlightVO> flightCache = new LinkedHashMap<>();
        for (Ticket t : allTickets) {
            flightCache.computeIfAbsent(t.getFlightId(), flightService::detail);
        }
        return orders.stream()
                .map(o -> {
                    List<TicketVO> vos = ticketsByOrder.getOrDefault(o.getId(), List.of()).stream()
                            .map(t -> new TicketVO(t, flightCache.get(t.getFlightId())))
                            .toList();
                    return new OrderDetailVO(o, vos);
                })
                .toList();
    }

    public Map<String, Object> statistics() {
        return statistics(LocalDate.now().minusDays(6), LocalDate.now());
    }

    public Map<String, Object> statistics(LocalDate startDate, LocalDate endDate) {
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        LocalDate start = startDate != null ? startDate : end.minusDays(6);
        if (start.isAfter(end)) {
            throw new BusinessException(400, "开始日期不能晚于结束日期");
        }

        LocalDate today = LocalDate.now();
        OrderMapper.OrderSummaryStats summary = orderMapper.selectSummaryStats(
                today.atStartOfDay(), today.plusDays(1).atStartOfDay());
        long orderCount = summary != null ? summary.getOrderCount() : 0L;
        BigDecimal revenue = (summary != null && summary.getRevenue() != null)
                ? summary.getRevenue().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        long todayCount = summary != null ? summary.getTodayOrderCount() : 0L;
        BigDecimal todayRevenue = (summary != null && summary.getTodayRevenue() != null)
                ? summary.getTodayRevenue().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        // 按日趋势由 MySQL GROUP BY 下推聚合，内存中仅补齐无成交日期的 0 值
        Map<LocalDate, BigDecimal> dailyRevMap = new LinkedHashMap<>();
        Map<LocalDate, Long> dailyCountMap = new LinkedHashMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            dailyRevMap.put(d, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dailyCountMap.put(d, 0L);
        }
        List<OrderMapper.DailyTrendStat> trendRows = orderMapper.selectDailyTrend(
                start.atStartOfDay(), end.plusDays(1).atStartOfDay());
        if (trendRows != null) {
            for (OrderMapper.DailyTrendStat row : trendRows) {
                if (row.getStatDate() != null && dailyRevMap.containsKey(row.getStatDate())) {
                    BigDecimal rev = row.getRevenue() != null
                            ? row.getRevenue().setScale(2, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                    dailyRevMap.put(row.getStatDate(), rev);
                    dailyCountMap.put(row.getStatDate(), row.getOrderCount());
                }
            }
        }
        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        dailyRevMap.forEach((day, rev) -> dailyTrend.add(Map.of(
                "date", day.toString(),
                "revenue", rev,
                "orderCount", dailyCountMap.get(day)
        )));

        List<TicketMapper.HotRouteStat> hotRouteRows = ticketMapper.selectHotRoutes(5);
        List<Map<String, Object>> hotRoutes = new ArrayList<>();
        if (hotRouteRows != null) {
            for (TicketMapper.HotRouteStat row : hotRouteRows) {
                hotRoutes.add(Map.of(
                        "flightNo", row.getFlightNo(),
                        "route", row.getDepartureCity() + " → " + row.getArrivalCity(),
                        "count", row.getTicketCount()));
            }
        }

        return Map.of(
                "orderCount", orderCount,
                "revenue", revenue,
                "todayOrderCount", todayCount,
                "todayRevenue", todayRevenue,
                "dailyTrend", dailyTrend,
                "hotRoutes", hotRoutes
        );
    }

    public void cancelExpiredOrders() {
        List<TicketOrder> expired = orderMapper.selectList(new LambdaQueryWrapper<TicketOrder>()
                .eq(TicketOrder::getStatus, OrderStateMachine.PENDING_PAYMENT.name())
                .lt(TicketOrder::getPayDeadline, LocalDateTime.now())
                .orderByAsc(TicketOrder::getId)
                .last("LIMIT 100"));
        for (TicketOrder order : expired) {
            try {
                cancelExpiredOrderInNewTx(order);
            } catch (Exception ignored) {
                // 单笔关单异常不影响同批次其他超时订单释放余票
            }
        }
    }

    /**
     * 供 RabbitMQ 延时死信队列精准关单调用。
     */
    @Transactional
    public boolean cancelOrderIfPending(Long orderId, String reason) {
        TicketOrder order = orderMapper.selectById(orderId);
        if (order == null || !OrderStateMachine.PENDING_PAYMENT.name().equals(order.getStatus())) {
            return false;
        }
        if (order.getPayDeadline() != null && order.getPayDeadline().isAfter(LocalDateTime.now())) {
            return false;
        }
        return cancelInternal(order, reason);
    }

    private void cancelExpiredOrderInNewTx(TicketOrder order) {
        if (transactionManager == null) {
            cancelInternal(order, "支付超时自动取消");
            return;
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.executeWithoutResult(status -> cancelInternal(order, "支付超时自动取消"));
    }

    private boolean cancelInternal(TicketOrder order, String reason) {
        int updated = orderMapper.compareAndSetStatus(
                order.getId(), OrderStateMachine.PENDING_PAYMENT.name(), OrderStateMachine.CANCELLED.name());
        if (updated == 0) {
            return false;
        }
        order.setStatus(OrderStateMachine.CANCELLED.name());
        List<Ticket> tickets = ticketsOf(order.getId());
        for (Ticket ticket : tickets) {
            if (TicketStateMachine.PENDING.name().equals(ticket.getStatus())
                    && ticketMapper.compareAndSetStatus(
                            ticket.getId(), TicketStateMachine.PENDING.name(), TicketStateMachine.CANCELLED.name()) == 1) {
                flightService.releaseSeats(ticket.getFlightId(), ticket.getCabinType(), 1);
                ticket.setStatus(TicketStateMachine.CANCELLED.name());
            }
        }
        return true;
    }

    private String toWalletOperationId(String scope, String operationId, String fallback) {
        String raw = StringUtils.hasText(operationId) ? operationId.trim() : fallback;
        if (raw.length() <= 36) {
            return raw;
        }
        return UUID.nameUUIDFromBytes((scope + ":" + raw).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private void refreshOrderAfterTicketChange(Long orderId) {
        List<Ticket> tickets = ticketsOf(orderId);
        boolean allRefunded = tickets.stream()
                .allMatch(t -> "REFUNDED".equals(t.getStatus()) || "CANCELLED".equals(t.getStatus()));
        TicketOrder order = orderMapper.selectById(orderId);
        if (allRefunded) {
            order.setStatus(OrderStateMachine.REFUNDED.name());
            orderMapper.updateById(order);
        }
    }

    private BigDecimal calcRefund(BigDecimal price, LocalDateTime departureTime) {
        long hours = Duration.between(LocalDateTime.now(), departureTime).toHours();
        if (hours >= 24) {
            return price;
        }
        if (hours >= 2) {
            return price.multiply(new BigDecimal("0.80")).setScale(2, RoundingMode.HALF_UP);
        }
        return price.multiply(new BigDecimal("0.50")).setScale(2, RoundingMode.HALF_UP);
    }

    private TicketOrder requireOperableOrder(Long orderId, AuthUser user) {
        TicketOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        if (order.getUserId().equals(user.getId()) || isAgentOrAdmin(user)) {
            return order;
        }
        throw new BusinessException(403, "不能操作他人订单");
    }

    private Ticket requireOperableTicket(Long ticketId, AuthUser user) {
        Ticket ticket = ticketMapper.selectById(ticketId);
        if (ticket == null) {
            throw new BusinessException("机票不存在");
        }
        if (ticket.getUserId().equals(user.getId()) || isAgentOrAdmin(user)) {
            return ticket;
        }
        throw new BusinessException(403, "不能操作他人机票");
    }

    private boolean isAgentOrAdmin(AuthUser user) {
        return "ADMIN".equals(user.getRole()) || "AGENT".equals(user.getRole());
    }

    private void recordAudit(Long userId, String action, String detail) {
        OperationLog log = new OperationLog();
        log.setUserId(userId);
        log.setAction(action);
        log.setDetail(detail);
        operationLogMapper.insert(log);
    }

    private List<Ticket> ticketsOf(Long orderId) {
        return ticketMapper.selectList(new LambdaQueryWrapper<Ticket>().eq(Ticket::getOrderId, orderId));
    }

    private TicketVO toTicketVO(Ticket ticket) {
        FlightVO flight = flightService.detail(ticket.getFlightId());
        return new TicketVO(ticket, flight);
    }

    private AuthUser currentUser() {
        return (AuthUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    private String normalizeCabin(String cabinType) {
        if ("BUSINESS".equalsIgnoreCase(cabinType)) {
            return "BUSINESS";
        }
        return "ECONOMY";
    }

    private String nextNo(String prefix) {
        return prefix + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 4).toUpperCase();
    }

    private static final Pattern BUSINESS_SEAT_PATTERN = Pattern.compile("^[1-3][ACDF]$");
    private static final Pattern ECONOMY_SEAT_PATTERN = Pattern.compile("^([4-9]|1[0-5])[A-F]$");

    private String resolveSeat(String requestedSeat, String cabin, java.util.Set<String> occupied) {
        if (StringUtils.hasText(requestedSeat)) {
            String seat = requestedSeat.trim().toUpperCase();
            boolean valid = "BUSINESS".equals(cabin)
                    ? BUSINESS_SEAT_PATTERN.matcher(seat).matches()
                    : ECONOMY_SEAT_PATTERN.matcher(seat).matches();
            if (!valid) {
                throw new BusinessException(400, "所选座位 " + seat + " 不属于" + ("BUSINESS".equals(cabin) ? "商务舱(1-3排 A/C/D/F)" : "经济舱(4-15排 A-F)"));
            }
            if (occupied.contains(seat)) {
                throw new BusinessException(409, "座位 " + seat + " 已被占用，请重新选座");
            }
            return seat;
        }
        if ("BUSINESS".equals(cabin)) {
            String[] cols = {"A", "C", "D", "F"};
            for (int r = 1; r <= 3; r++) {
                for (String c : cols) {
                    String candidate = r + c;
                    if (!occupied.contains(candidate)) {
                        return candidate;
                    }
                }
            }
            return "B" + String.format("%02d", occupied.size() + 1);
        } else {
            String[] cols = {"A", "B", "C", "D", "E", "F"};
            for (int r = 4; r <= 30; r++) {
                for (String c : cols) {
                    String candidate = r + c;
                    if (!occupied.contains(candidate)) {
                        return candidate;
                    }
                }
            }
            return "E" + String.format("%02d", occupied.size() + 1);
        }
    }

    public record PassengerReq(String name, String idCard, String phone, String seatNo) {
        public PassengerReq(String name, String idCard, String phone) {
            this(name, idCard, phone, null);
        }
    }
    public record CreateOrderReq(Long flightId, String cabinType, List<PassengerReq> passengers,
                                 Long targetUserId, String vipCode) {}
    public record TicketVO(Ticket ticket, FlightVO flight) {}
    public record OrderDetailVO(TicketOrder order, List<TicketVO> tickets) {}
}
