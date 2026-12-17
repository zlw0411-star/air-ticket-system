package com.airline.ticket.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderMapper extends BaseMapper<TicketOrder> {

    @Update("""
            UPDATE ticket_order
            SET status = 'PAID',
                paid_amount = #{paidAmount},
                paid_at = #{paidAt},
                payer_user_id = #{payerUserId}
            WHERE id = #{id}
              AND status = 'PENDING_PAYMENT'
            """)
    int markPaidIfPending(@Param("id") Long id,
                          @Param("paidAmount") BigDecimal paidAmount,
                          @Param("paidAt") LocalDateTime paidAt,
                          @Param("payerUserId") Long payerUserId);

    @Update("""
            UPDATE ticket_order
            SET status = #{toStatus}
            WHERE id = #{id}
              AND status = #{fromStatus}
            """)
    int compareAndSetStatus(@Param("id") Long id,
                            @Param("fromStatus") String fromStatus,
                            @Param("toStatus") String toStatus);

    @Select("""
            SELECT
              COUNT(*) AS orderCount,
              COALESCE(SUM(paid_amount), 0) AS revenue,
              COALESCE(SUM(CASE WHEN paid_at >= #{todayStart} AND paid_at < #{todayEnd} THEN 1 ELSE 0 END), 0) AS todayOrderCount,
              COALESCE(SUM(CASE WHEN paid_at >= #{todayStart} AND paid_at < #{todayEnd} THEN paid_amount ELSE 0 END), 0) AS todayRevenue
            FROM ticket_order
            WHERE status IN ('PAID', 'REFUNDED')
            """)
    OrderSummaryStats selectSummaryStats(@Param("todayStart") LocalDateTime todayStart,
                                         @Param("todayEnd") LocalDateTime todayEnd);

    @Select("""
            SELECT
              DATE(COALESCE(paid_at, created_at)) AS statDate,
              COUNT(*) AS orderCount,
              COALESCE(SUM(paid_amount), 0) AS revenue
            FROM ticket_order
            WHERE status IN ('PAID', 'REFUNDED')
              AND COALESCE(paid_at, created_at) >= #{rangeStart}
              AND COALESCE(paid_at, created_at) < #{rangeEnd}
            GROUP BY DATE(COALESCE(paid_at, created_at))
            ORDER BY statDate ASC
            """)
    List<DailyTrendStat> selectDailyTrend(@Param("rangeStart") LocalDateTime rangeStart,
                                          @Param("rangeEnd") LocalDateTime rangeEnd);

    @Data
    class OrderSummaryStats {
        private long orderCount;
        private BigDecimal revenue;
        private long todayOrderCount;
        private BigDecimal todayRevenue;
    }

    @Data
    class DailyTrendStat {
        private LocalDate statDate;
        private long orderCount;
        private BigDecimal revenue;
    }
}
