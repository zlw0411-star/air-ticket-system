package com.airline.ticket.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface TicketMapper extends BaseMapper<Ticket> {
    @Select("""
            SELECT seat_no FROM ticket
            WHERE flight_id = #{flightId}
              AND status IN ('PENDING', 'ISSUED', 'RESCHEDULED')
              AND seat_no IS NOT NULL
            """)
    List<String> selectOccupiedSeats(@Param("flightId") Long flightId);
}
