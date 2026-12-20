package org.example.service;

import org.example.entity.CommunicationRecord;
import org.example.entity.Conversation;
import org.example.mapper.CommunicationRecordMapper;
import org.example.mapper.ConversationMapper;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话关闭链路的单元测试。
 *
 * 覆盖 2026-12-07 实测发现的两个真实问题：
 *   ① 0 轮空会话被关闭时，仍会用空文本发起一次真实的大模型调用——
 *      额度正常时白白烧配额，降级时还会把「会话摘要暂不可用」写进
 *      一个根本没有内容的会话，让用户误以为沟通记录丢了；
 *   ② 重复关闭已结束的会话，会再次调用大模型并覆盖 endedAt，
 *      用户连点两次「结束本次沟通」就多烧一次额度。
 */
class ConversationCloseTest {

    private final ConversationMapper conversationMapper = mock(ConversationMapper.class);
    private final CommunicationRecordMapper recordMapper = mock(CommunicationRecordMapper.class);
    private final LLMService llmService = mock(LLMService.class);

    private ConversationService service() {
        return new ConversationService(conversationMapper, recordMapper, llmService);
    }

    /** 空会话：没有任何沟通记录 */
    private Conversation emptyConversation() {
        Conversation c = new Conversation();
        c.setId(99L);
        c.setUserId(1L);
        c.setScene("daily");
        c.setStatus(ConversationService.STATUS_OPEN);
        c.setTurnCount(0);
        return c;
    }

    /** 已结束且已有摘要的会话 */
    private Conversation closedConversation(String summary) {
        Conversation c = emptyConversation();
        c.setStatus(ConversationService.STATUS_CLOSED);
        c.setSummary(summary);
        return c;
    }

    /** 反射调用私有关闭方法，避开 public 重载里的权限校验分支 */
    private String closeViaService(Conversation conv) throws Exception {
        Method m = ConversationService.class.getDeclaredMethod("closeConversation", Conversation.class);
        m.setAccessible(true);
        return (String) m.invoke(service(), conv);
    }

    @Test
    @DisplayName("0 轮空会话关闭时不应调用大模型")
    void shouldNotCallLLMForEmptyConversation() throws Exception {
        when(recordMapper.selectList(any())).thenReturn(List.of());

        String summary = closeViaService(emptyConversation());

        verify(llmService, never()).summarizeConversation(any());
        JSONObject o = new JSONObject(summary);
        assertTrue(o.optBoolean("_empty"), "空会话摘要应带 _empty 标记，实际为：" + summary);
        assertFalse(o.optBoolean("_degraded"), "空会话不是降级，不应标 _degraded");
        assertEquals("本次会话没有产生沟通内容。", o.optString("process"));
        assertEquals(0, o.optJSONArray("conclusions").length());
        assertEquals(0, o.optJSONArray("pending").length());
    }

    @Test
    @DisplayName("空会话关闭后应写入摘要并置为 CLOSED")
    void shouldCloseEmptyConversationWithoutLLM() throws Exception {
        when(recordMapper.selectList(any())).thenReturn(List.of());
        Conversation conv = emptyConversation();

        closeViaService(conv);

        assertEquals(ConversationService.STATUS_CLOSED, conv.getStatus());
        assertTrue(conv.getSummary() != null && !conv.getSummary().isBlank(), "空会话也应写入摘要");
        verify(conversationMapper).updateById(conv);
    }

    @Test
    @DisplayName("重复关闭已结束的会话应幂等：不再调用大模型，原摘要保持不变")
    void shouldBeIdempotentWhenClosingTwice() throws Exception {
        String original = "{\"process\":\"原有摘要\",\"conclusions\":[],\"pending\":[]}";
        Conversation conv = closedConversation(original);
        when(conversationMapper.selectById(99L)).thenReturn(conv);

        String summary = service().closeConversation(1L, 99L);

        verify(llmService, never()).summarizeConversation(any());
        assertEquals(original, summary, "重复关闭应返回原有摘要，不应被覆盖");
        verify(conversationMapper, never()).updateById(any(Conversation.class));
    }

    @Test
    @DisplayName("重复关闭且原摘要为空时，应回落到空会话摘要而不是返回 null")
    void shouldFallbackWhenClosedWithoutSummary() throws Exception {
        Conversation conv = closedConversation(null);
        when(conversationMapper.selectById(99L)).thenReturn(conv);

        String summary = service().closeConversation(1L, 99L);

        verify(llmService, never()).summarizeConversation(any());
        JSONObject o = new JSONObject(summary);
        assertTrue(o.optBoolean("_empty"), "应回落到空会话摘要，实际为：" + summary);
    }

    @Test
    @DisplayName("有内容的会话关闭时仍应正常调用大模型并保留摘要")
    void shouldStillCallLLMForNonEmptyConversation() throws Exception {
        CommunicationRecord r = new CommunicationRecord();
        r.setId(1L);
        r.setTranscript("你好，我要挂号。");
        r.setSummaryJson("{\"key_request\":\"挂号\"}");
        when(recordMapper.selectList(any())).thenReturn(List.of(r));
        when(llmService.summarizeConversation(any()))
                .thenReturn("{\"process\":\"完成挂号\",\"conclusions\":[],\"pending\":[]}");
        Conversation conv = emptyConversation();

        String summary = closeViaService(conv);

        verify(llmService).summarizeConversation(any());
        assertFalse(summary.contains("_empty"), "有内容的会话不应标 _empty");
        assertEquals(ConversationService.STATUS_CLOSED, conv.getStatus());
    }
}
