package com.airline.ticket.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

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

    /**
     * 当前读（FOR UPDATE）：避免 MySQL REPEATABLE READ 快照读导致多事务并发抢同一物理座位重座。
     */
    @Select("""
            SELECT seat_no FROM ticket
            WHERE flight_id = #{flightId}
              AND status IN ('PENDING', 'ISSUED', 'RESCHEDULED')
              AND seat_no IS NOT NULL
            FOR UPDATE
            """)
    List<String> selectOccupiedSeatsForUpdate(@Param("flightId") Long flightId);

    @Update("""
            UPDATE ticket
            SET status = #{toStatus}
            WHERE id = #{id}
              AND status = #{fromStatus}
            """)
    int compareAndSetStatus(@Param("id") Long id,
                            @Param("fromStatus") String fromStatus,
                            @Param("toStatus") String toStatus);

    @Select("""
            SELECT
              f.flight_no AS flightNo,
              f.departure_city AS departureCity,
              f.arrival_city AS arrivalCity,
              COUNT(t.id) AS ticketCount
            FROM ticket t
            JOIN flight f ON f.id = t.flight_id
            WHERE t.status IN ('ISSUED', 'RESCHEDULED')
            GROUP BY t.flight_id, f.flight_no, f.departure_city, f.arrival_city
            ORDER BY ticketCount DESC
            LIMIT #{limit}
            """)
    List<HotRouteStat> selectHotRoutes(@Param("limit") int limit);

    @Data
    class HotRouteStat {
        private String flightNo;
        private String departureCity;
        private String arrivalCity;
        private long ticketCount;
    }
}
