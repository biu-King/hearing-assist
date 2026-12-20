package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.entity.Conversation;

/**
 * 会话表 Mapper，继承 MyBatis-Plus 的 BaseMapper。
 */
@Mapper
public interface ConversationMapper extends BaseMapper<Conversation> {
}
