package com.airline.ticket.user;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class UserService {
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final VipLevelService vipLevelService;

    public UserService(UserMapper userMapper,
                       PasswordEncoder passwordEncoder,
                       ApplicationEventPublisher eventPublisher,
                       VipLevelService vipLevelService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.eventPublisher = eventPublisher;
        this.vipLevelService = vipLevelService;
    }

    public SysUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !StringUtils.hasText(auth.getName())) {
            throw new BusinessException(401, "未登录");
        }
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, auth.getName()));
        if (user == null) {
            throw new BusinessException(401, "用户不存在");
        }
        return user;
    }

    public SysUser updateProfile(String realName, String phone, String email) {
        SysUser user = currentUser();
        user.setRealName(realName);
        user.setPhone(phone);
        user.setEmail(email);
        userMapper.updateById(user);
        eventPublisher.publishEvent(new UserSecurityChangedEvent(user.getId(), false));
        return user;
    }

    public void changePassword(String oldPassword, String newPassword) {
        SysUser user = currentUser();
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new BusinessException("原密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userMapper.updateById(user);
        eventPublisher.publishEvent(new UserSecurityChangedEvent(user.getId(), true));
    }

    public PageResult<SysUser> adminList(String keyword, int page, int size) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(SysUser::getUsername, keyword)
                    .or().like(SysUser::getRealName, keyword)
                    .or().like(SysUser::getPhone, keyword));
        }
        wrapper.orderByDesc(SysUser::getCreatedAt);
        Page<SysUser> result = userMapper.selectPage(
                new Page<>(PageResult.clampPage(page), PageResult.clampSize(size)), wrapper);
        return new PageResult<>(result.getTotal(), result.getRecords());
    }

    public PageResult<UserVO> passengerListVO(String keyword, int page, int size) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, "PASSENGER");
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(SysUser::getUsername, keyword)
                    .or().like(SysUser::getRealName, keyword)
                    .or().like(SysUser::getPhone, keyword));
        }
        wrapper.orderByDesc(SysUser::getCreatedAt);
        Page<SysUser> result = userMapper.selectPage(
                new Page<>(PageResult.clampPage(page), PageResult.clampSize(size)), wrapper);
        return new PageResult<>(result.getTotal(), result.getRecords().stream().map(this::toVO).toList());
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
            eventPublisher.publishEvent(new UserSecurityChangedEvent(id, true));
        } else {
            eventPublisher.publishEvent(new UserSecurityChangedEvent(id, false));
        }
    }
}
