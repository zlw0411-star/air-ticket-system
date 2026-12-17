package com.airline.ticket;

import com.airline.ticket.order.OrderService;
import com.airline.ticket.user.VipLevelService;
import com.airline.ticket.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 真实 MySQL 8 容器集成测试（使用 Testcontainers）。
 * 本机无 Docker 时通过 disabledWithoutDocker = true 自动跳过；GitHub Actions 自动拉起真实容器完整验证 Flyway V1~V4 与钱包幂等。
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class AirlineFlowIntegrationTest {

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("airline_ticket_test")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("app.jwt.secret", () -> "dGVzdC1qd3Qtc2VjcmV0LWtleS0zMi1ieXRlcy1sb25nLTIwMjY=");
        registry.add("app.redis.enabled", () -> "false");
        registry.add("app.rabbitmq.enabled", () -> "false");
    }

    @Autowired
    private VipLevelService vipLevelService;

    @Autowired
    private WalletService walletService;

    @Autowired
    private OrderService orderService;

    @Test
    void flywayMigrationsAndWalletIdempotencyWorkAgainstRealMysql() {
        assertTrue(vipLevelService.listAll().size() >= 4);

        var first = walletService.recharge(1L, new BigDecimal("200.00"), "TC集成测试", "99999999-9999-4999-8999-999999999999");
        var replay = walletService.recharge(1L, new BigDecimal("200.00"), "TC集成测试", "99999999-9999-4999-8999-999999999999");

        assertEquals(first.wallet().getBalance(), replay.wallet().getBalance());
        assertEquals(first.transaction().getId(), replay.transaction().getId());

        var stats = orderService.statistics();
        assertNotNull(stats.get("orderCount"));
        assertNotNull(stats.get("dailyTrend"));
        assertNotNull(stats.get("hotRoutes"));
    }
}
