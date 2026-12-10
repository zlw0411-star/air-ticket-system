package com.airline.ticket.wallet;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserWalletMapper extends BaseMapper<UserWallet> {
    @Select("SELECT * FROM user_wallet WHERE user_id = #{userId} FOR UPDATE")
    UserWallet selectForUpdate(@Param("userId") Long userId);
}
