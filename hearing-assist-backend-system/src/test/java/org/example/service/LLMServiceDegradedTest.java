package org.example.service;

import org.example.config.QianfanConfig;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 大模型不可用时的降级摘要单元测试。
 *
 * 背景：早期降级实现只截取前 50 字，time/place/todos 全为空。
 * 在诊室、柜台这类网络差或凭证受限的真实场景里，界面等于什么都不给，
 * 降级形同虚设。现改为从原文「抽取」结构化字段（摘录而非生成，不引入幻觉）。
 *
 * buildDegradedSummary 是私有方法，这里通过反射直达，避免为了可测性
 * 把内部实现暴露成公开 API。
 */
class LLMServiceDegradedTest {

    /** 构造不带外部调用的服务实例，仅用于测试纯逻辑 */
    private final LLMService service = new LLMService(new QianfanConfig());

    /**
     * 反射调用私有降级摘要方法。
     *
     * @param transcript 原文
     * @return 降级摘要 JSON
     * @throws Exception 反射异常
     */
    private JSONObject degrade(String transcript) throws Exception {
        Method m = LLMService.class.getDeclaredMethod("buildDegradedSummary", String.class, String.class);
        m.setAccessible(true);
        return new JSONObject((String) m.invoke(service, transcript, "invalid_model"));
    }

    @Test
    @DisplayName("医疗场景：抽取时间、地点与待办")
    void extractsMedicalScene() throws Exception {
        JSONObject o = degrade("你这个头晕，要先去二楼抽个血，下午三点到我这儿拿结果期间别吃油腻的，多喝水休息。");
        assertEquals("下午三点", o.optString("time"));
        assertEquals("二楼", o.optString("place"));
        assertEquals("要先去二楼抽个血", o.optString("key_request"));
        assertTrue(o.optJSONArray("todos").length() > 0);
        assertTrue(o.optBoolean("_degraded"));
    }

    @Test
    @DisplayName("政务场景：多个时间不漏、不重复，地点带窗口号")
    void extractsGovernmentScene() throws Exception {
        JSONObject o = degrade("您这个业务要本人带身份证办理，今天下午四点前都可以超过四点就得明天早上九点再来，要不要我先给您取个号？");
        String time = o.optString("time");
        assertTrue(time.contains("今天下午四点"));
        assertTrue(time.contains("明天早上九点"));
        // 子串重复是曾经出现过的问题：「今天下午四点」之后又匹配到「四点」
        assertFalse(time.endsWith("、四点"));
    }

    @Test
    @DisplayName("地点前的方位介词被去掉")
    void stripsPrepositionFromPlace() throws Exception {
        JSONObject o = degrade("请携带身份证和户口本，到3号窗口办理，明天上午九点半开始受理");
        assertEquals("3号窗口", o.optString("place"));
    }

    @Test
    @DisplayName("无有效信息时不编造字段")
    void doesNotFabricate() throws Exception {
        JSONObject o = degrade("你好");
        assertEquals("", o.optString("time"));
        assertEquals("", o.optString("place"));
        assertEquals(0, o.optJSONArray("todos").length());
        assertTrue(o.optBoolean("_degraded"));
    }

    @Test
    @DisplayName("空输入不抛异常")
    void handlesEmpty() throws Exception {
        JSONObject o = degrade(null);
        assertTrue(o.optBoolean("_degraded"));
        assertEquals(0, o.optJSONArray("todos").length());
    }

    @Test
    @DisplayName("降级时也给出回复建议，不再是空数组")
    void degradedStillGivesReplies() throws Exception {
        JSONObject o = degrade("你这个头晕，要先去二楼抽个血，下午三点到我这儿拿结果期间别吃油腻的，多喝水休息。");
        JSONArray replies = o.optJSONArray("reply_suggestions");
        assertTrue(replies != null && replies.length() > 0, "降级也必须给出回复建议");

        String first = replies.getString(0);
        assertTrue(first.startsWith("好的，我记一下："), "首条应是复述确认句：" + first);
        // 复述句里的成分都来自原文，不得出现原文没有的事实
        assertTrue(first.contains("下午三点"), "复述应含抽取到的时间：" + first);
        assertFalse(first.contains("account_overdue"), "不得泄漏技术细节：" + first);

        // 通用句始终有：没听清时的正当出口
        boolean hasGeneral = false;
        for (int i = 0; i < replies.length(); i++) {
            if (replies.getString(i).contains("再说一遍")) hasGeneral = true;
        }
        assertTrue(hasGeneral, "应保留通用沟通句：" + replies);
    }

    @Test
    @DisplayName("诉求里的地点不重复出现在复述句中")
    void replyDoesNotRepeatPlace() throws Exception {
        JSONObject o = degrade("要先去二楼抽个血，下午三点到我这儿拿结果。");
        String first = o.optJSONArray("reply_suggestions").getString(0);
        int floorCount = first.split("二楼", -1).length - 1;
        assertEquals(1, floorCount, "地点只应出现一次：" + first);
    }

    @Test
    @DisplayName("原文没有要点时，只给通用句，不硬凑复述")
    void replyFallsBackToGeneralOnly() throws Exception {
        JSONObject o = degrade("好的。");
        JSONArray replies = o.optJSONArray("reply_suggestions");
        assertTrue(replies.length() >= 2, "应至少有通用句：" + replies);
        assertFalse(replies.getString(0).startsWith("好的，我记一下："), "没有要点就不该硬凑复述");
    }

    @Test
    @DisplayName("会话级摘要输入为空时返回空会话摘要，而不是发起上游调用")
    void skipsUpstreamCallForEmptyConversation() {
        LLMService svc = new LLMService(new QianfanConfig());

        for (String input : new String[]{null, "", "   "}) {
            JSONObject o = new JSONObject(svc.summarizeConversation(input));
            assertTrue(o.optBoolean("_empty"),
                    "空输入应返回空会话摘要标记，实际为：" + o);
            assertFalse(o.optBoolean("_degraded"),
                    "空输入不是降级，不应标 _degraded");
            assertEquals("本次会话没有产生沟通内容。", o.optString("process"));
            assertEquals(0, o.optJSONArray("conclusions").length());
            assertEquals(0, o.optJSONArray("pending").length());
        }
    }
}
