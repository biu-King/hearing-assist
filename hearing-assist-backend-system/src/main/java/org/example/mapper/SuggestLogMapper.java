package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.entity.SuggestLog;

/**
 * 表达预测反馈 Mapper，继承 MyBatis-Plus 的 BaseMapper。
 */
@Mapper
public interface SuggestLogMapper extends BaseMapper<SuggestLog> {
}
