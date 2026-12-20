package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.entity.Admin;

/**
 * 管理员表 Mapper，继承 MyBatis-Plus 的 BaseMapper。
 */
@Mapper
public interface AdminMapper extends BaseMapper<Admin> {
}