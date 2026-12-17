package com.airline.ticket.idempotency;

import com.airline.ticket.common.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 端到端幂等服务（借鉴 campus-card-system 的 operationId 唯一约束模式）。
 * 若客户端传入 Idempotency-Key / operationId，则按 (userId, bizType, operationId) 保证只执行一次并重放结果。
 */
@Service
public class IdempotencyService {
    private static final Pattern VALID_KEY = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private final IdempotencyRecordMapper mapper;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyRecordMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public <T> T execute(Long userId, String bizType, String operationId, Class<T> resultType, Supplier<T> action) {
        if (!StringUtils.hasText(operationId)) {
            return action.get();
        }
        String key = operationId.trim();
        if (!VALID_KEY.matcher(key).matches()) {
            throw new BusinessException(400, "Idempotency-Key 格式无效（需 8-64 位字母数字或中划线）");
        }

        IdempotencyRecord existing = find(userId, bizType, key);
        if (existing != null) {
            return handleExisting(existing, resultType);
        }

        IdempotencyRecord record = new IdempotencyRecord();
        record.setUserId(userId);
        record.setBizType(bizType);
        record.setOperationId(key);
        record.setStatus("PROCESSING");
        try {
            mapper.insert(record);
        } catch (DuplicateKeyException dup) {
            IdempotencyRecord concurrent = mapper.selectCurrentByKey(userId, bizType, key);
            if (concurrent == null) {
                concurrent = find(userId, bizType, key);
            }
            if (concurrent != null) {
                return handleExisting(concurrent, resultType);
            }
            throw new BusinessException(409, "相同操作正在处理中，请稍后查询结果");
        }

        try {
            T result = action.get();
            record.setStatus("COMPLETED");
            record.setResponseJson(serialize(result));
            mapper.updateById(record);
            return result;
        } catch (RuntimeException ex) {
            mapper.deleteById(record.getId());
            throw ex;
        }
    }

    private IdempotencyRecord find(Long userId, String bizType, String key) {
        return mapper.selectOne(new LambdaQueryWrapper<IdempotencyRecord>()
                .eq(IdempotencyRecord::getUserId, userId)
                .eq(IdempotencyRecord::getBizType, bizType)
                .eq(IdempotencyRecord::getOperationId, key));
    }

    private <T> T handleExisting(IdempotencyRecord existing, Class<T> resultType) {
        if ("COMPLETED".equals(existing.getStatus())) {
            return deserialize(existing.getResponseJson(), resultType);
        }
        throw new BusinessException(409, "相同操作正在处理中，请勿重复提交");
    }

    private String serialize(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化幂等响应失败", e);
        }
    }

    private <T> T deserialize(String json, Class<T> resultType) {
        if (json == null || resultType == Void.class) {
            return null;
        }
        try {
            return objectMapper.readValue(json, resultType);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("反序列化幂等响应失败", e);
        }
    }
}
