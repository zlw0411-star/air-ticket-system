package com.airline.ticket.ai;

import com.airline.ticket.common.PageResult;
import com.airline.ticket.flight.FlightService;
import com.airline.ticket.flight.FlightVO;
import com.airline.ticket.user.VipLevel;
import com.airline.ticket.user.VipLevelService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiAssistantServiceTest {

    @Mock private FlightService flightService;
    @Mock private VipLevelService vipLevelService;

    @Test
    void localToolRouterReturnsRealFlightsAndVipPriceWithoutApiKey() {
        AiProperties props = new AiProperties();
        props.setEnabled(true);
        props.setApiKey("");

        VipLevel gold = new VipLevel();
        gold.setCode("GOLD");
        gold.setName("金卡会员");
        gold.setDiscountRate(new BigDecimal("0.90"));

        FlightVO flight = new FlightVO();
        flight.setFlightNo("CA1501");
        flight.setAirline("中国国航");
        flight.setDepartureCity("北京");
        flight.setArrivalCity("上海");
        flight.setDepartureTime(LocalDateTime.of(2026, 12, 12, 8, 30));
        flight.setEconomyPrice(new BigDecimal("1000.00"));
        flight.setEconomyAvailable(42);

        when(vipLevelService.defaultLevel()).thenReturn(gold);
        when(flightService.cities()).thenReturn(List.of("北京", "上海", "广州"));
        when(flightService.search("北京", "上海", null, 1, 20)).thenReturn(new PageResult<>(1L, List.of(flight)));

        AiAssistantService service = new AiAssistantService(props, flightService, vipLevelService, RestClient.builder());
        AiAssistantService.ChatReply reply = service.chat("帮我查北京飞上海的航班，顺便说下退票规则");

        assertEquals("LOCAL_TOOL_ROUTER", reply.mode());
        assertTrue(reply.toolsUsed().contains("search_flights"));
        assertTrue(reply.toolsUsed().contains("refund_reschedule_policy"));
        assertTrue(reply.reply().contains("CA1501"));
        assertTrue(reply.reply().contains("900.00"));
        assertEquals(1, reply.flights().size());
        assertEquals("CA1501", reply.flights().get(0).flightNo());
        assertEquals(new BigDecimal("900.00"), reply.flights().get(0).vipEconomyPrice());
    }
}
