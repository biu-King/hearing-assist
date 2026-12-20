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
 * 沟通教练能力单元测试。
 *
 * 背景：教练是我方区别于同类听障沟通工具的核心能力——
 * 市面上的工具止步于「把声音变成字」，教练反过来告诉用户
 * 「该追问什么、哪些事项还没落实、哪些数字要再核一遍」。
 *
 * 两条链路都要守住：
 * 1. 正常链路：模型返回的结构要被收敛成字段齐备、数组有界的稳定结构；
 * 2. 降级链路：大模型不可用时必须给出「宁可少给也不能编」的结果——
 *    risk 只摘录原文中真实出现过的信息，clarify/strategy 只做场景通用建议。
 */
class LLMServiceCoachTest {

    /** 构造一个上游必定不可达的服务实例：连接被拒会立即失败，不产生外网流量 */
    private LLMService offlineService() {
        QianfanConfig config = new QianfanConfig();
        config.setApiKey("test-key");
        // 指向本地未监听端口，连接立即被拒，用于验证降级路径
        config.setBaseUrl("http://127.0.0.1:1/chat/completions");
        return new LLMService(config);
    }

    /** 反射调用私有降级教练方法 */
    private JSONObject degrade(String transcript, String scene) throws Exception {
        Method m = LLMService.class.getDeclaredMethod("buildDegradedCoach", String.class, String.class);
        m.setAccessible(true);
        return new JSONObject((String) m.invoke(offlineService(), transcript, scene));
    }

    /** 反射调用私有结构收敛方法 */
    private JSONObject normalize(JSONObject raw) throws Exception {
        Method m = LLMService.class.getDeclaredMethod("normalizeCoach", JSONObject.class);
        m.setAccessible(true);
        return (JSONObject) m.invoke(offlineService(), raw);
    }

    // ==================== 降级链路 ====================

    @Test
    @DisplayName("降级教练：只摘录原文真实出现的金额与时间，不编造")
    void degradedCoachExtractsOnlyRealFacts() throws Exception {
        JSONObject o = degrade("这个药一共128元，下午三点来拿报告。", "medical");

        JSONArray risk = o.optJSONArray("risk");
        assertTrue(risk.length() > 0, "应至少摘录到金额或时间，实际为：" + risk);
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < risk.length(); i++) joined.append(risk.optString(i, "")).append('|');
        assertTrue(joined.toString().contains("128") || joined.toString().contains("下午三点"),
                "摘录内容应来自原文，实际为：" + joined);
        assertTrue(o.optBoolean("_degraded"), "应标记为降级结果");
    }

    @Test
    @DisplayName("降级教练：优先复用各轮「诉求」摘要来提示待落实事项")
    void degradedCoachUsesKeyRequestFromTranscript() throws Exception {
        String transcript = "第1轮：这个是恒温阀老化了，换一个就行，配件费是85元。\n"
                + "  诉求：更换老化的恒温阀\n"
                + "第2轮：保修是半年。\n"
                + "  诉求：确认更换配件的价格并索要保修凭证\n";
        JSONObject o = degrade(transcript, "daily");
        JSONArray missed = o.optJSONArray("missed");
        assertTrue(missed.length() > 0, "应从诉求摘要中提取待落实事项，实际为：" + missed);
        assertTrue(missed.optString(0).contains("恒温阀"),
                "应包含识别阶段抽好的诉求内容，实际为：" + missed.optString(0));
    }

    @Test
    @DisplayName("降级教练：追问优先锚定原文真实数字，不是场景套话")
    void degradedCoachClarifyAnchorsRealFacts() throws Exception {
        JSONObject o = degrade("换一个恒温阀，配件费是85元，我的手机号是13812345678。", "daily");

        JSONArray clarify = o.optJSONArray("clarify");
        assertTrue(clarify.length() > 0, "应给出追问建议");
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < clarify.length(); i++) joined.append(clarify.optString(i, "")).append('|');
        assertTrue(joined.toString().contains("85元"),
                "应从原文抽到金额并生成复述确认，实际为：" + joined);
        assertTrue(joined.toString().contains("13812345678"),
                "应从原文抽到号码并生成复述确认，实际为：" + joined);
        // 抽到具体信息后，追问不该再是清一色的场景套话
        assertFalse(joined.toString().contains("麻烦您再说一遍可以吗？"),
                "已有真实数字时不应再拿通用套话占位，实际为：" + joined);
    }

    @Test
    @DisplayName("降级教练：没有具体信息时回落到场景通用追问")
    void degradedCoachClarifyFallsBackToScene() throws Exception {
        JSONObject o = degrade("您好，我们慢慢说。", "medical");

        JSONArray clarify = o.optJSONArray("clarify");
        assertTrue(clarify.length() > 0, "即使没有可抽取信息，也要给出能说的话");
        assertTrue(clarify.optString(0).contains("检查"),
                "医疗场景应回落到医疗追问，实际为：" + clarify.optString(0));
    }

    @Test
    @DisplayName("降级教练：没有数字时不硬造风险项")
    void degradedCoachDoesNotFabricateRisk() throws Exception {
        JSONObject o = degrade("你好啊，我们慢慢说。", "daily");
        assertEquals(0, o.optJSONArray("risk").length(),
                "原文没有金额时间等信息时不应编造风险项");
    }

    @Test
    @DisplayName("降级教练：追问建议随场景变化")
    void degradedCoachVariesByScene() throws Exception {
        JSONObject medical = degrade("好的。", "medical");
        JSONObject shopping = degrade("好的。", "shopping");
        assertNotSameList(medical.optJSONArray("clarify"), shopping.optJSONArray("clarify"));
        assertTrue(medical.optJSONArray("clarify").length() > 0, "医疗场景应给出追问建议");
        assertTrue(shopping.optJSONArray("clarify").length() > 0, "购物场景应给出追问建议");
    }

    @Test
    @DisplayName("降级教练：策略建议始终存在且不超上限")
    void degradedCoachAlwaysHasStrategy() throws Exception {
        for (String scene : new String[]{"medical", "shopping", "transport", "government", "daily"}) {
            JSONObject o = degrade("随便说点什么。", scene);
            assertEquals(1, o.optJSONArray("strategy").length(), scene + " 场景应有一条策略建议");
        }
    }

    // ==================== 空输入 ====================

    @Test
    @DisplayName("空输入返回空教练结果，不发起上游调用")
    void emptyInputReturnsEmptyResult() {
        LLMService svc = offlineService();
        for (String input : new String[]{null, "", "   "}) {
            JSONObject o = new JSONObject(svc.coach(input, "medical"));
            assertTrue(o.optBoolean("_empty"), "空输入应带 _empty 标记，实际为：" + o);
            assertFalse(o.optBoolean("_degraded"), "空输入不是降级，不应标 _degraded");
            assertEquals(0, o.optJSONArray("clarify").length());
            assertEquals(0, o.optJSONArray("risk").length());
        }
    }

    // ==================== 结构收敛 ====================

    @Test
    @DisplayName("模型返回超长内容时被裁剪到上限")
    void normalizeCapsArraySizeAndItemLength() throws Exception {
        JSONObject raw = new JSONObject();
        JSONArray clarify = new JSONArray();
        for (int i = 0; i < 9; i++) clarify.put("追问问题" + i);
        raw.put("clarify", clarify);
        raw.put("missed", new JSONArray().put("x".repeat(200)));

        JSONObject o = normalize(raw);
        assertEquals(4, o.optJSONArray("clarify").length(), "追问建议最多 4 条");
        assertTrue(o.optJSONArray("missed").optString(0).length() <= 40, "单项长度应被裁剪");
    }

    @Test
    @DisplayName("模型漏字段或返回非数组时补齐为空数组")
    void normalizeFillsMissingFields() throws Exception {
        JSONObject raw = new JSONObject();
        raw.put("clarify", "这不是数组");

        JSONObject o = normalize(raw);
        assertTrue(o.has("clarify"));
        assertTrue(o.optJSONArray("clarify").length() == 0, "非法字段应归零而不是抛异常");
        assertTrue(o.has("missed"));
        assertTrue(o.has("strategy"));
        assertTrue(o.has("risk"));
    }

    @Test
    @DisplayName("收敛结果丢弃多余字段，保证前端结构稳定")
    void normalizeDropsUnknownFields() throws Exception {
        JSONObject raw = new JSONObject();
        raw.put("clarify", new JSONArray().put("这个费用包含复查吗？"));
        raw.put("unexpected", "模型自己加的字段");

        JSONObject o = normalize(raw);
        assertFalse(o.has("unexpected"), "未知字段不应透传给前端");
    }

    /** 断言两个数组内容不相同 */
    private void assertNotSameList(JSONArray a, JSONArray b) {
        assertFalse(a.toString().equals(b.toString()), "不同场景的追问建议不应完全相同");
    }
}
