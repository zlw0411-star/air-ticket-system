package com.airline.ticket.auth;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.security.JwtService;
import com.airline.ticket.user.SysUser;
import com.airline.ticket.user.UserMapper;
import com.airline.ticket.user.UserVO;
import com.airline.ticket.user.VipLevel;
import com.airline.ticket.user.VipLevelService;
import com.airline.ticket.wallet.WalletService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class AuthService {
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final VipLevelService vipLevelService;
    private final WalletService walletService;

    public AuthService(UserMapper userMapper,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       VipLevelService vipLevelService,
                       WalletService walletService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.vipLevelService = vipLevelService;
        this.walletService = walletService;
    }

    @Transactional
    public Map<String, Object> register(RegisterReq req) {
        if (req == null || isBlank(req.username()) || isBlank(req.password()) || isBlank(req.realName())) {
            throw new BusinessException("用户名、密码和姓名不能为空");
        }
        if (req.password().trim().length() < 6) {
            throw new BusinessException("密码长度不能少于 6 位");
        }
        if (containsUnsafeHtml(req.username()) || containsUnsafeHtml(req.realName())) {
            throw new BusinessException("用户名和姓名不能包含特殊 HTML 字符");
        }
        if (!isBlank(req.email()) && !req.email().trim().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BusinessException("邮箱格式不正确");
        }
        if (!isBlank(req.phone()) && !req.phone().trim().matches("^1[3-9]\\d{9}$")) {
            throw new BusinessException("手机号格式不正确");
        }
        if (!isBlank(req.idCard()) && !req.idCard().trim().matches("^[0-9]{17}[0-9Xx]$")) {
            throw new BusinessException("身份证号必须为18位有效格式");
        }
        Long count = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.username()));
        if (count > 0) {
            throw new BusinessException("用户名已存在");
        }
        VipLevel defaultVip = vipLevelService.defaultLevel();
        SysUser user = new SysUser();
        user.setUsername(req.username());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRealName(req.realName());
        user.setIdCard(req.idCard());
        user.setPhone(req.phone());
        user.setEmail(req.email());
        user.setRole("PASSENGER");
        user.setVipLevelId(defaultVip.getId());
        user.setEnabled(true);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException dup) {
            throw new BusinessException("用户名已存在");
        }
        walletService.ensureWallet(user.getId());
        return loginPayload(user);
    }

    public Map<String, Object> login(LoginReq req) {
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.username()));
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new BusinessException(401, "用户名或密码错误");
        }
        if (!Boolean.TRUE.equals(user.getEnabled())) {
            throw new BusinessException("账号已被禁用");
        }
        walletService.ensureWallet(user.getId());
        return loginPayload(user);
    }

    private Map<String, Object> loginPayload(SysUser user) {
        VipLevel vip = vipLevelService.findById(user.getVipLevelId());
        return Map.of("token", jwtService.generate(user), "user", UserVO.from(user, vip));
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private boolean containsUnsafeHtml(String value) {
        return value != null && (value.contains("<") || value.contains(">"));
    }

    public record RegisterReq(String username, String password, String realName, String idCard, String phone, String email) {}
    public record LoginReq(String username, String password) {}
}
