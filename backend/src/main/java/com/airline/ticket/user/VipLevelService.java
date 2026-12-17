package com.airline.ticket.user;

import com.airline.ticket.common.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

@Service
public class VipLevelService {
    private static final BigDecimal DEFAULT_DISCOUNT = new BigDecimal("1.00");

    private final VipLevelMapper vipLevelMapper;
    private final UserMapper userMapper;
    private final ApplicationEventPublisher eventPublisher;

    public VipLevelService(VipLevelMapper vipLevelMapper, UserMapper userMapper) {
        this(vipLevelMapper, userMapper, null);
    }

    @Autowired
    public VipLevelService(VipLevelMapper vipLevelMapper,
                           UserMapper userMapper,
                           ApplicationEventPublisher eventPublisher) {
        this.vipLevelMapper = vipLevelMapper;
        this.userMapper = userMapper;
        this.eventPublisher = eventPublisher;
    }

    public List<VipLevel> listAll() {
        return vipLevelMapper.selectList(new LambdaQueryWrapper<VipLevel>().orderByAsc(VipLevel::getMinSpend));
    }

    public VipLevel findById(Long id) {
        if (id == null) {
            return defaultLevel();
        }
        VipLevel level = vipLevelMapper.selectById(id);
        return (level != null && Boolean.TRUE.equals(level.getEnabled())) ? level : defaultLevel();
    }

    public VipLevel findByCode(String code) {
        if (!StringUtils.hasText(code)) {
            return defaultLevel();
        }
        VipLevel level = vipLevelMapper.selectOne(new LambdaQueryWrapper<VipLevel>()
                .eq(VipLevel::getCode, code.trim().toUpperCase()));
        return level != null ? level : defaultLevel();
    }

    public VipLevel defaultLevel() {
        VipLevel normal = vipLevelMapper.selectOne(new LambdaQueryWrapper<VipLevel>().eq(VipLevel::getCode, "NORMAL"));
        if (normal != null) {
            return normal;
        }
        VipLevel fallback = new VipLevel();
        fallback.setCode("NORMAL");
        fallback.setName("普通会员");
        fallback.setDiscountRate(DEFAULT_DISCOUNT);
        fallback.setMinSpend(BigDecimal.ZERO);
        fallback.setEnabled(true);
        return fallback;
    }

    public VipLevel resolveForUser(Long userId) {
        if (userId == null) {
            return defaultLevel();
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null || user.getVipLevelId() == null) {
            return defaultLevel();
        }
        return findById(user.getVipLevelId());
    }

    public BigDecimal resolveDiscountRate(Long userId) {
        VipLevel level = resolveForUser(userId);
        BigDecimal rate = level.getDiscountRate();
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(DEFAULT_DISCOUNT) > 0) {
            return DEFAULT_DISCOUNT;
        }
        return rate;
    }

    public VipLevel save(VipSaveReq req) {
        validateReq(req);
        String code = req.code().trim().toUpperCase();
        VipLevel existing = vipLevelMapper.selectOne(new LambdaQueryWrapper<VipLevel>().eq(VipLevel::getCode, code));
        if (existing != null) {
            throw new BusinessException("会员等级编码已存在");
        }
        VipLevel level = new VipLevel();
        level.setCode(code);
        level.setName(req.name().trim());
        level.setDiscountRate(req.discountRate());
        level.setMinSpend(req.minSpend());
        level.setEnabled(req.enabled() == null || req.enabled());
        vipLevelMapper.insert(level);
        return level;
    }

    public VipLevel update(Long id, VipSaveReq req) {
        validateReq(req);
        VipLevel level = vipLevelMapper.selectById(id);
        if (level == null) {
            throw new BusinessException("会员等级不存在");
        }
        level.setName(req.name().trim());
        level.setDiscountRate(req.discountRate());
        level.setMinSpend(req.minSpend());
        if (req.enabled() != null) {
            level.setEnabled(req.enabled());
        }
        vipLevelMapper.updateById(level);
        return level;
    }

    public void assignToUser(Long userId, Long vipLevelId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        VipLevel level = vipLevelMapper.selectById(vipLevelId);
        if (level == null || !Boolean.TRUE.equals(level.getEnabled())) {
            throw new BusinessException("会员等级不存在或未启用");
        }
        user.setVipLevelId(level.getId());
        userMapper.updateById(user);
        evictUserAuthCache(userId);
    }

    /**
     * 根据用户累计消费额自动晋级会员等级（只升不降）。
     */
    public void evaluateAutoUpgrade(Long userId, BigDecimal totalSpent) {
        if (userId == null || totalSpent == null) {
            return;
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            return;
        }
        List<VipLevel> enabledLevels = vipLevelMapper.selectList(
                new LambdaQueryWrapper<VipLevel>().eq(VipLevel::getEnabled, true));
        VipLevel best = enabledLevels.stream()
                .filter(l -> l.getMinSpend() != null && totalSpent.compareTo(l.getMinSpend()) >= 0)
                .max(Comparator.comparing(VipLevel::getMinSpend))
                .orElse(null);
        if (best == null) {
            return;
        }
        VipLevel current = user.getVipLevelId() == null ? null : vipLevelMapper.selectById(user.getVipLevelId());
        if (current == null || best.getDiscountRate().compareTo(current.getDiscountRate()) < 0) {
            user.setVipLevelId(best.getId());
            userMapper.updateById(user);
            evictUserAuthCache(userId);
        }
    }

    private void evictUserAuthCache(Long userId) {
        if (eventPublisher != null && userId != null) {
            eventPublisher.publishEvent(new UserSecurityChangedEvent(userId, false));
        }
    }

    private void validateReq(VipSaveReq req) {
        if (req == null || !StringUtils.hasText(req.code()) || !StringUtils.hasText(req.name())) {
            throw new BusinessException("会员等级编码和名称不能为空");
        }
        if (req.discountRate() == null
                || req.discountRate().compareTo(new BigDecimal("0.10")) < 0
                || req.discountRate().compareTo(DEFAULT_DISCOUNT) > 0) {
            throw new BusinessException("折扣率必须在 0.10 到 1.00 之间");
        }
        if (req.minSpend() == null || req.minSpend().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("累计消费门槛不能为负数");
        }
    }

    public record VipSaveReq(String code, String name, BigDecimal discountRate, BigDecimal minSpend, Boolean enabled) {}
}
