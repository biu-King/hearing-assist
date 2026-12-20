package org.example.service;

import org.example.entity.CommunicationRecord;
import org.example.entity.Conversation;
import org.example.mapper.CommunicationRecordMapper;
import org.example.mapper.ConversationMapper;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 沟通教练链路的单元测试。
 *
 * 教练与会话级摘要观察的是同一次沟通，因此二者必须基于同一份拼接文本——
 * 若各自拼接，很容易出现「摘要说清了但教练没看到」这种口径不一致，
 * 用户会困惑于同一个问题为什么两处给的说法不一样。
 * 拼接逻辑已抽为 joinTranscript，这里把「两者同源」这件事钉住。
 */
class ConversationCoachTest {

    private final ConversationMapper conversationMapper = mock(ConversationMapper.class);
    private final CommunicationRecordMapper recordMapper = mock(CommunicationRecordMapper.class);
    private final LLMService llmService = mock(LLMService.class);

    private ConversationService service() {
        return new ConversationService(conversationMapper, recordMapper, llmService);
    }

    /** 属于用户 1 的进行中会话 */
    private Conversation openConversation() {
        Conversation c = new Conversation();
        c.setId(20L);
        c.setUserId(1L);
        c.setScene("daily");
        c.setStatus(ConversationService.STATUS_OPEN);
        c.setTurnCount(2);
        return c;
    }

    private CommunicationRecord record(long id, String transcript, String summaryJson) {
        CommunicationRecord r = new CommunicationRecord();
        r.setId(id);
        r.setTranscript(transcript);
        r.setSummaryJson(summaryJson);
        return r;
    }

    @Test
    @DisplayName("教练请求把各轮原文与诉求一并交给大模型")
    void shouldPassTranscriptWithKeyRequestsToLLM() {
        Conversation conv = openConversation();
        when(conversationMapper.selectById(20L)).thenReturn(conv);
        when(recordMapper.selectList(any())).thenReturn(List.of(
                record(1L, "这个是恒温阀老化了，换一个就行，配件费是85元。",
                        "{\"key_request\":\"更换老化的恒温阀\"}"),
                record(2L, "保修是半年。", "{\"key_request\":\"确认保修期限\"}")
        ));
        when(llmService.coach(any(), eq("daily")))
                .thenReturn("{\"clarify\":[],\"missed\":[],\"strategy\":[],\"risk\":[]}");

        String result = service().coach(1L, 20L, "daily");

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(llmService).coach(captor.capture(), eq("daily"));
        String sent = captor.getValue();
        assertTrue(sent.contains("第1轮："), "应带轮次序号，实际为：" + sent);
        assertTrue(sent.contains("第2轮："), "应带轮次序号，实际为：" + sent);
        assertTrue(sent.contains("诉求：更换老化的恒温阀"),
                "应带上识别阶段抽好的诉求，实际为：" + sent);
        assertTrue(sent.contains("85元"), "应带上原文，实际为：" + sent);
        assertTrue(result.contains("risk"), "应返回教练结果");
    }

    @Test
    @DisplayName("无权访问的会话返回 null，不发起上游调用")
    void shouldRejectForeignConversation() {
        Conversation conv = openConversation();
        conv.setUserId(999L);
        when(conversationMapper.selectById(20L)).thenReturn(conv);

        assertNull(service().coach(1L, 20L, "daily"));
        verify(llmService, never()).coach(any(), any());
    }

    @Test
    @DisplayName("会话不存在时返回 null")
    void shouldReturnNullForMissingConversation() {
        when(conversationMapper.selectById(20L)).thenReturn(null);

        assertNull(service().coach(1L, 20L, "daily"));
        verify(llmService, never()).coach(any(), any());
    }

    @Test
    @DisplayName("空会话不发起真实调用，返回带 _empty 标记的空结果")
    void shouldSkipUpstreamForEmptyConversation() {
        Conversation conv = openConversation();
        conv.setTurnCount(0);
        when(conversationMapper.selectById(20L)).thenReturn(conv);
        when(recordMapper.selectList(any())).thenReturn(List.of());
        when(llmService.coach("", "daily"))
                .thenReturn("{\"clarify\":[],\"missed\":[],\"strategy\":[],\"risk\":[],\"_empty\":true}");

        String result = service().coach(1L, 20L, "daily");

        verify(llmService).coach(eq(""), eq("daily"));
        JSONObject o = new JSONObject(result);
        assertTrue(o.optBoolean("_empty"), "空会话应带 _empty 标记，实际为：" + result);
        assertEquals(0, o.optJSONArray("clarify").length());
    }

    @Test
    @DisplayName("教练与摘要使用同一份拼接文本")
    void shouldUseSameTranscriptForSummaryAndCoach() {
        Conversation conv = openConversation();
        when(conversationMapper.selectById(20L)).thenReturn(conv);
        when(recordMapper.selectList(any())).thenReturn(List.of(
                record(1L, "费用是85元。", "{\"key_request\":\"确认费用\"}")
        ));
        when(llmService.summarizeConversation(any())).thenReturn("{\"process\":\"p\",\"conclusions\":[],\"pending\":[]}");
        when(llmService.coach(any(), any())).thenReturn("{\"clarify\":[],\"missed\":[],\"strategy\":[],\"risk\":[]}");

        service().coach(1L, 20L, "daily");
        ArgumentCaptor<String> coachText = ArgumentCaptor.forClass(String.class);
        verify(llmService).coach(coachText.capture(), any());

        // 关闭会话走的是同一条 joinTranscript 路径
        service().closeConversation(1L, 20L);
        ArgumentCaptor<String> summaryText = ArgumentCaptor.forClass(String.class);
        verify(llmService).summarizeConversation(summaryText.capture());

        assertEquals(summaryText.getValue(), coachText.getValue(),
                "摘要与教练看到的必须是同一份文本，否则两处结论会互相打架");
    }
}
