package com.airline.ticket.order;

import com.airline.ticket.common.ApiResponse;
import com.airline.ticket.flight.FlightService;
import com.airline.ticket.flight.FlightVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 航班可视化选座接口：返回机舱布局与当前已占用座位号。
 */
@RestController
@RequestMapping("/api/flights")
public class FlightSeatController {
    private final FlightService flightService;
    private final TicketMapper ticketMapper;

    public FlightSeatController(FlightService flightService, TicketMapper ticketMapper) {
        this.flightService = flightService;
        this.ticketMapper = ticketMapper;
    }

    @GetMapping("/{id}/seats")
    public ApiResponse<Map<String, Object>> seatMap(@PathVariable Long id) {
        FlightVO flight = flightService.detail(id);
        List<String> occupied = ticketMapper.selectOccupiedSeats(id);
        return ApiResponse.ok(Map.of(
                "flightId", flight.getId(),
                "flightNo", flight.getFlightNo(),
                "aircraftType", flight.getAircraftType(),
                "occupiedSeats", occupied != null ? occupied : List.of(),
                "businessRows", List.of(1, 2, 3),
                "businessCols", List.of("A", "C", "D", "F"),
                "economyRows", List.of(4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
                "economyCols", List.of("A", "B", "C", "D", "E", "F")
        ));
    }
}
