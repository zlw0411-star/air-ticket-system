package com.airline.ticket.user;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.airline.ticket.security.AuthUser;
import com.airline.ticket.security.JwtService;
import com.airline.ticket.security.TokenBlacklistService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class UserService {
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenBlacklistService tokenBlacklistService;
    private final JwtService jwtService;
    private final VipLevelService vipLevelService;

    public UserService(UserMapper userMapper,
                       PasswordEncoder passwordEncoder,
                       TokenBlacklistService tokenBlacklistService,
                       JwtService jwtService,
                       VipLevelService vipLevelService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.tokenBlacklistService = tokenBlacklistService;
        this.jwtService = jwtService;
        this.vipLevelService = vipLevelService;
    }

    public SysUser currentUser() {
        AuthUser authUser = (AuthUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return userMapper.selectById(authUser.getId());
    }

    public SysUser updateProfile(String realName, String phone, String email) {
        SysUser user = currentUser();
        user.setRealName(realName);
        user.setPhone(phone);
        user.setEmail(email);
        userMapper.updateById(user);
        tokenBlacklistService.evictUserCache(user.getId());
        return user;
    }

    public void changePassword(String oldPassword, String newPassword) {
        SysUser user = currentUser();
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new BusinessException("原密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userMapper.updateById(user);
        tokenBlacklistService.revokeAllUserTokens(user.getId(), jwtService.getExpireMillis());
    }

    public PageResult<SysUser> adminList(String keyword, int page, int size) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(SysUser::getUsername, keyword)
                    .or().like(SysUser::getRealName, keyword)
                    .or().like(SysUser::getPhone, keyword));
        }
        wrapper.orderByDesc(SysUser::getCreatedAt);
        Page<SysUser> result = userMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getTotal(), result.getRecords());
    }

    public UserVO toVO(SysUser user) {
        if (user == null) {
            return null;
        }
        VipLevel level = vipLevelService.findById(user.getVipLevelId());
        return UserVO.from(user, level);
    }

    public UserVO currentUserVO() {
        return toVO(currentUser());
    }

    public PageResult<UserVO> adminListVO(String keyword, int page, int size) {
        PageResult<SysUser> result = adminList(keyword, page, size);
        return new PageResult<>(result.getTotal(), result.getRecords().stream().map(this::toVO).toList());
    }

    public void updateStatus(Long id, Boolean enabled) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if ("ADMIN".equals(user.getRole()) && Boolean.FALSE.equals(enabled)) {
            throw new BusinessException("不能禁用管理员账号");
        }
        user.setEnabled(enabled);
        userMapper.updateById(user);
        if (!Boolean.TRUE.equals(enabled)) {
            tokenBlacklistService.revokeAllUserTokens(id, jwtService.getExpireMillis());
        } else {
            tokenBlacklistService.evictUserCache(id);
        }
    }
}
