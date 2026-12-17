package com.airline.ticket.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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
}
