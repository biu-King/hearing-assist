package org.example.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.example.entity.CommunicationRecord;
import org.example.mapper.CommunicationRecordMapper;
import org.example.mapper.ConversationMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话记录增量拉取的单元测试。
 *
 * 「沟通回放」面板每完成一轮录音就要刷新一次。若每次都把整场会话重拉一遍，
 * 代价随轮次线性上升——而听障用户恰恰最容易在一个会话里聊很久。
 * 这里把增量游标的行为钉住，防止后续改动不小心又退回全量。
 */
class ConversationRecordsTest {

    private final ConversationMapper conversationMapper = mock(ConversationMapper.class);
    private final CommunicationRecordMapper recordMapper = mock(CommunicationRecordMapper.class);
    private final LLMService llmService = mock(LLMService.class);

    private ConversationService service () {
        return new ConversationService(conversationMapper, recordMapper, llmService);
    }

    /**
     * LambdaQueryWrapper 的列名解析依赖 MyBatis-Plus 的实体缓存，
     * 缓存是在应用启动时由 MyBatis 建立的，纯单元测试里需要手工补上。
     */
    @BeforeAll
    static void initEntityCache () {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                CommunicationRecord.class);
    }

    /** 捕获传给 Mapper 的查询条件，取出其中绑定的参数值 */
    @SuppressWarnings("unchecked")
    private Collection<Object> capturedParamValues () {
        ArgumentCaptor<Wrapper<CommunicationRecord>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(recordMapper).selectList(captor.capture());
        // getParamNameValuePairs 定义在 AbstractWrapper 上，Wrapper 接口里没有
        AbstractWrapper<?, ?, ?> wrapper = (AbstractWrapper<?, ?, ?>) captor.getValue();
        // 条件值是在渲染 SQL 时才绑定进参数表的，先渲染一次
        wrapper.getSqlSegment();
        return wrapper.getParamNameValuePairs().values();
    }

    @Test
    @DisplayName("带游标时只查询游标之后的记录")
    void shouldQueryOnlyRecordsAfterCursor () {
        when(recordMapper.selectList(any())).thenReturn(List.of());

        service().listRecords(20L, 8L);

        Collection<Object> values = capturedParamValues();
        assertTrue(values.contains(20L), "应带上会话 ID 条件，实际参数：" + values);
        assertTrue(values.contains(8L), "应带上 id 游标条件，实际参数：" + values);
    }

    @Test
    @DisplayName("不带游标时取全部记录")
    void shouldQueryAllRecordsWithoutCursor () {
        when(recordMapper.selectList(any())).thenReturn(List.of());

        service().listRecords(20L, null);

        Collection<Object> values = capturedParamValues();
        assertTrue(values.contains(20L), "应带上会话 ID 条件，实际参数：" + values);
        assertFalse(values.contains(0L), "不应带上 id 游标条件，实际参数：" + values);
        assertEquals(1, values.size(), "无游标时只应有会话 ID 一个条件，实际参数：" + values);
    }

    @Test
    @DisplayName("非法游标按全量处理，不会把回放清空")
    void shouldTreatInvalidCursorAsFullQuery () {
        when(recordMapper.selectList(any())).thenReturn(List.of());

        service().listRecords(20L, 0L);

        Collection<Object> values = capturedParamValues();
        assertEquals(1, values.size(), "非正数游标不应追加条件，实际参数：" + values);
    }

    @Test
    @DisplayName("没有新记录时返回空列表，前端据此保持原样不动")
    void shouldReturnEmptyWhenNoNewRecords () {
        when(recordMapper.selectList(any())).thenReturn(List.of());

        List<CommunicationRecord> result = service().listRecords(20L, 99L);

        assertTrue(result.isEmpty(), "没有更新时应返回空列表，实际为：" + result.size() + " 条");
    }
}
