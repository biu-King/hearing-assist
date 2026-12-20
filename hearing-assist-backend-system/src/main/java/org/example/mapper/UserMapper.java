package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.entity.User;

/**
 * 用户表 Mapper，继承 MyBatis-Plus 的 BaseMapper，
 * 开箱即得 insert / selectById / selectList / updateById / deleteById 等基础方法。
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}