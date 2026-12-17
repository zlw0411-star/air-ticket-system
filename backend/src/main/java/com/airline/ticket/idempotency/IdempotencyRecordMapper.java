package com.airline.ticket.idempotency;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IdempotencyRecordMapper extends BaseMapper<IdempotencyRecord> {

    /**
     * 当前读（FOR SHARE）：避免 MySQL REPEATABLE READ 下捕获 DuplicateKeyException 后普通快照读看不到并发已提交的 COMPLETED 记录。
     */
    @Select("""
            SELECT * FROM idempotency_record
            WHERE user_id = #{userId}
              AND biz_type = #{bizType}
              AND operation_id = #{operationId}
            LIMIT 1
            FOR SHARE
            """)
    IdempotencyRecord selectCurrentByKey(@Param("userId") Long userId,
                                         @Param("bizType") String bizType,
                                         @Param("operationId") String operationId);
}
