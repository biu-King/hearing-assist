package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.entity.UserTerm;

/**
 * 用户术语词库 Mapper，继承 MyBatis-Plus 的 BaseMapper。
 */
@Mapper
public interface UserTermMapper extends BaseMapper<UserTerm> {
}
