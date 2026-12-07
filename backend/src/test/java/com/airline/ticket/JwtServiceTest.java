package com.airline.ticket;

import com.airline.ticket.security.JwtService;
import com.airline.ticket.user.SysUser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class JwtServiceTest {
    @Test
    void generateAndParse() {
        JwtService jwtService = new JwtService("unit-test-only-secret-key-not-for-runtime-use", 12);
        SysUser user = new SysUser();
        user.setId(1L);
        user.setUsername("admin");
        user.setRole("ADMIN");
        String token1 = jwtService.generate(user);
        String token2 = jwtService.generate(user);
        assertEquals("1", jwtService.parse(token1).getSubject());
        assertEquals("admin", jwtService.parse(token1).get("username"));
        assertNotNull(jwtService.parse(token1).getId());
        assertNotEquals(jwtService.parse(token1).getId(), jwtService.parse(token2).getId());
        assertEquals(12 * 3600_000L, jwtService.getExpireMillis());
    }
}
