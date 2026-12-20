package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.entity.EmergencyCard;

/**
 * 紧急沟通卡 Mapper，继承 MyBatis-Plus 的 BaseMapper。
 */
@Mapper
public interface EmergencyCardMapper extends BaseMapper<EmergencyCard> {
}
