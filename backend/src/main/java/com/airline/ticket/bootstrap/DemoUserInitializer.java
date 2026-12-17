package com.airline.ticket.bootstrap;

import com.airline.ticket.user.SysUser;
import com.airline.ticket.user.UserMapper;
import com.airline.ticket.user.VipLevel;
import com.airline.ticket.user.VipLevelService;
import com.airline.ticket.wallet.WalletService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class DemoUserInitializer implements CommandLineRunner {
    private static final String DEMO_USER_SEED_OP = "00000000-0000-4000-8000-000000000001";
    private static final String DEMO_AGENT_SEED_OP = "00000000-0000-4000-8000-000000000002";

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final VipLevelService vipLevelService;
    private final WalletService walletService;

    public DemoUserInitializer(UserMapper userMapper,
                               PasswordEncoder passwordEncoder,
                               VipLevelService vipLevelService,
                               WalletService walletService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.vipLevelService = vipLevelService;
        this.walletService = walletService;
    }

    @Override
    public void run(String... args) {
        SysUser admin = ensureUser("admin", "Admin123", "系统管理员", "ADMIN", "NORMAL");
        walletService.ensureWallet(admin.getId());

        SysUser agent = ensureUser("agent", "Agent123", "机场值机代理", "AGENT", "NORMAL");
        walletService.recharge(agent.getId(), new BigDecimal("20000.00"), "演示代理初始化资金", DEMO_AGENT_SEED_OP);

        SysUser passenger = ensureUser("user", "User123", "演示乘客", "PASSENGER", "SILVER");
        walletService.recharge(passenger.getId(), new BigDecimal("5000.00"), "演示乘客初始化资金", DEMO_USER_SEED_OP);
    }

    private SysUser ensureUser(String username, String password, String realName, String role, String vipCode) {
        SysUser existing = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (existing != null) {
            return existing;
        }
        VipLevel vip = vipLevelService.findByCode(vipCode);
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRealName(realName);
        user.setRole(role);
        user.setVipLevelId(vip.getId());
        user.setEnabled(true);
        user.setPhone(switch (role) {
            case "ADMIN" -> "13800000000";
            case "AGENT" -> "13700000000";
            default -> "13900000000";
        });
        user.setEmail(username + "@demo.local");
        userMapper.insert(user);
        return user;
    }
}
