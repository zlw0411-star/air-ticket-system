package com.airline.ticket.idempotency;

import com.airline.ticket.common.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private IdempotencyRecordMapper mapper;

    private IdempotencyService service;

    @BeforeEach
    void setUp() {
        service = new IdempotencyService(mapper, new ObjectMapper());
    }

    @Test
    void replaysCompletedResponseWithoutReExecutingAction() {
        IdempotencyRecord existing = new IdempotencyRecord();
        existing.setStatus("COMPLETED");
        existing.setResponseJson("\"ORDER-OK\"");
        when(mapper.selectOne(any())).thenReturn(existing);

        AtomicInteger counter = new AtomicInteger(0);
        String result = service.execute(1L, "ORDER_CREATE", "11111111-1111-4111-8111-111111111111", String.class, () -> {
            counter.incrementAndGet();
            return "NEW";
        });

        assertEquals("ORDER-OK", result);
        assertEquals(0, counter.get());
        verify(mapper, never()).insert(any(IdempotencyRecord.class));
    }

    @Test
    void rejectsConcurrentProcessingKey() {
        IdempotencyRecord existing = new IdempotencyRecord();
        existing.setStatus("PROCESSING");
        when(mapper.selectOne(any())).thenReturn(existing);

        BusinessException ex = assertThrows(BusinessException.class, () ->
                service.execute(1L, "ORDER_PAY", "22222222-2222-4222-8222-222222222222", String.class, () -> "OK"));
        assertEquals(409, ex.getCode());
    }

    @Test
    void rejectsMalformedKey() {
        assertThrows(BusinessException.class, () ->
                service.execute(1L, "ORDER_PAY", "bad key!", String.class, () -> "OK"));
    }

    @Test
    void replaysCompletedRecordViaCurrentReadOnDuplicateKey() {
        IdempotencyRecord completed = new IdempotencyRecord();
        completed.setStatus("COMPLETED");
        completed.setResponseJson("\"CONCURRENT-OK\"");

        when(mapper.selectOne(any())).thenReturn(null);
        when(mapper.insert(any(IdempotencyRecord.class)))
                .thenThrow(new org.springframework.dao.DuplicateKeyException("dup"));
        when(mapper.selectCurrentByKey(1L, "ORDER_PAY", "33333333-3333-4333-8333-333333333333"))
                .thenReturn(completed);

        String result = service.execute(1L, "ORDER_PAY", "33333333-3333-4333-8333-333333333333",
                String.class, () -> "SHOULD-NOT-RUN");
        assertEquals("CONCURRENT-OK", result);
    }
}
