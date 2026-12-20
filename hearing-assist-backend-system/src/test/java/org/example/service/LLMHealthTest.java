package org.example.service;

import org.example.config.QianfanConfig;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 大模型健康自检与模型清单探测的单元测试。
 *
 * 覆盖 2026-12-07 实测发现的两类真实问题：
 *   ① 账号级欠费（account_overdue）此前会被归入「其他异常」，无法区分于模型名错误；
 *   ② 模型名过期（invalid_model）时，没有自动给出账号实际可用模型的机制。
 */
class LLMHealthTest {

    private LLMService service() {
        return new LLMService(new QianfanConfig());
    }

    private Method method(String name, Class<?>... params) throws Exception {
        Method m = LLMService.class.getDeclaredMethod(name, params);
        m.setAccessible(true);
        return m;
    }

    @Test
    @DisplayName("account_overdue 应被识别为账号级欠费，而不是普通服务异常")
    void shouldExplainAccountOverdue() throws Exception {
        String body = "{\"error\":{\"code\":\"account_overdue\",\"message\":\"Access denied due to overdue account\"}}";
        String[] explained = (String[]) method("explainHttpFailure", int.class, String.class)
                .invoke(service(), 429, body);

        assertEquals("account_overdue", explained[1]);
        assertTrue(explained[0].contains("欠费") || explained[0].contains("额度"),
                "应明确提示欠费或额度问题，实际为：" + explained[0]);
        assertTrue(explained[0].contains("规则抽取"), "应说明已降级，实际为：" + explained[0]);
    }

    @Test
    @DisplayName("invalid_model 应与 invalid_token 区分开——两者处置方式完全不同")
    void shouldDistinguishModelAndToken() throws Exception {
        Method m = method("explainHttpFailure", int.class, String.class);

        String[] model = (String[]) m.invoke(service(), 400,
                "{\"error\":{\"code\":\"invalid_model\",\"message\":\"model not exist\"}}");
        String[] token = (String[]) m.invoke(service(), 401,
                "{\"error\":{\"code\":\"invalid_token\",\"message\":\"invalid token\"}}");

        assertEquals("invalid_model", model[1]);
        assertEquals("invalid_token", token[1]);
        assertTrue(model[0].contains("模型"), "invalid_model 应指向模型问题：" + model[0]);
        assertTrue(token[0].contains("Key"), "invalid_token 应指向 Key 问题：" + token[0]);
        assertFalse(model[0].equals(token[0]), "两类错误的说明不应相同");
    }

    @Test
    @DisplayName("账号级错误应被判定为「所有模型都会被拒」，以便停止无意义的逐个探测")
    void shouldDetectAccountLevelErrors() throws Exception {
        Method m = method("isAccountLevelCode", String.class);

        assertTrue((Boolean) m.invoke(service(), "account_overdue"));
        assertTrue((Boolean) m.invoke(service(), "invalid_token"));
        assertTrue((Boolean) m.invoke(service(), "401"));
        assertTrue((Boolean) m.invoke(service(), "403"));
        assertFalse((Boolean) m.invoke(service(), "invalid_model"));
        assertFalse((Boolean) m.invoke(service(), "429"));
    }

    @Test
    @DisplayName("模型清单端点应从对话端点正确推导")
    void shouldDeriveModelsEndpoint() throws Exception {
        QianfanConfig cfg = new QianfanConfig();
        cfg.setBaseUrl("https://qianfan.baidubce.com/v2/chat/completions");
        LLMService svc = new LLMService(cfg);

        String models = (String) method("modelsEndpoint").invoke(svc);
        assertEquals("https://qianfan.baidubce.com/v2/models", models);

        String chat = (String) method("chatEndpoint").invoke(svc);
        assertEquals("https://qianfan.baidubce.com/v2/chat/completions", chat);
    }

    @Test
    @DisplayName("供应商识别应覆盖千帆与主流 OpenAI 兼容厂商")
    void shouldResolveProvider() throws Exception {
        Method m = method("resolveProvider");

        QianfanConfig q = new QianfanConfig();
        q.setBaseUrl("https://qianfan.baidubce.com/v2/chat/completions");
        assertEquals("百度千帆", m.invoke(new LLMService(q)));

        QianfanConfig d = new QianfanConfig();
        d.setBaseUrl("https://api.deepseek.com/chat/completions");
        assertEquals("DeepSeek", m.invoke(new LLMService(d)));

        QianfanConfig z = new QianfanConfig();
        z.setBaseUrl("https://open.bigmodel.cn/api/paas/v4/chat/completions");
        assertEquals("智谱GLM", m.invoke(new LLMService(z)));
    }

    @Test
    @DisplayName("推荐模型应优先取首选清单中可用且响应快的，避免推荐 embedding 类模型")
    void shouldPickPreferredModel() throws Exception {
        Method m = method("pickRecommended", java.util.List.class, java.util.List.class);

        LLMService.ModelProbe fast = new LLMService.ModelProbe("ernie-5.5-flash-preview", true, 3400, "可正常调用");
        LLMService.ModelProbe slow = new LLMService.ModelProbe("ernie-5.1", true, 19600, "可正常调用");
        LLMService.ModelProbe dead = new LLMService.ModelProbe("ernie-4.5-turbo-32k", false, 800, "invalid_model");

        String picked = (String) m.invoke(service(), java.util.List.of(fast, slow, dead), java.util.List.of("a"));
        assertEquals("ernie-5.5-flash-preview", picked, "应优先选首选清单中排前的可用模型");
    }

    @Test
    @DisplayName("首选清单未命中时，应在可用模型里挑响应最快的")
    void shouldFallBackToFastestUsable() throws Exception {
        Method m = method("pickRecommended", java.util.List.class, java.util.List.class);

        LLMService.ModelProbe slow = new LLMService.ModelProbe("some-random-model", true, 9000, "可正常调用");
        LLMService.ModelProbe quick = new LLMService.ModelProbe("another-random-model", true, 1200, "可正常调用");

        String picked = (String) m.invoke(service(), java.util.List.of(slow, quick), java.util.List.of("a"));
        assertEquals("another-random-model", picked);
    }

    @Test
    @DisplayName("全部模型不可用时，给出优先清单中的候选模型名（但不冒充已验证可用）")
    void shouldNotRecommendWhenAllUnusable() throws Exception {
        Method m = method("pickRecommended", java.util.List.class, java.util.List.class);

        LLMService.ModelProbe dead = new LLMService.ModelProbe("ernie-4.5-turbo-32k", false, 800, "invalid_model");
        String picked = (String) m.invoke(service(), java.util.List.of(dead), java.util.List.of("ernie-4.5-turbo-32k"));

        assertNotNull(picked);
        // 推荐值的唯一用途就是复制进 application.yml 的 model 字段，
        // 一旦混入说明文字，复制过去就变成上游不认识的模型名了。
        assertFalse(picked.contains("（"), "推荐模型名不应混入说明文字，实际为：" + picked);
        assertFalse(picked.contains("待额度"), "推荐模型名不应混入说明文字，实际为：" + picked);
        assertTrue(picked.matches("[A-Za-z0-9._-]+"), "推荐模型名应为纯模型标识，实际为：" + picked);
    }

    @Test
    @DisplayName("推荐说明应与模型名分离：账号级错误时说明额度恢复后自动生效")
    void shouldSeparateRecommendedNoteFromModelName() throws Exception {
        Method m = method("buildRecommendedNote", String.class, String.class, java.util.List.class);

        String note = (String) m.invoke(service(), "ernie-5.5-flash-preview", "account_overdue",
                java.util.List.of(new LLMService.ModelProbe("ernie-5.5-flash-preview", false, 300, "账号欠费")));

        assertNotNull(note);
        assertTrue(note.contains("额度") || note.contains("账号"), "说明应指出账号/额度原因：" + note);
        assertFalse(note.contains("ernie-5.5-flash-preview"), "说明里重复模型名没有必要：" + note);
    }

    @Test
    @DisplayName("已实测通过的模型，说明应明确告知可直接配置")
    void shouldNoteVerifiedModel() throws Exception {
        Method m = method("buildRecommendedNote", String.class, String.class, java.util.List.class);

        String note = (String) m.invoke(service(), "ernie-5.5-flash-preview", null,
                java.util.List.of(new LLMService.ModelProbe("ernie-5.5-flash-preview", true, 3400, "可正常调用")));

        assertNotNull(note);
        assertTrue(note.contains("可直接"), "应说明可直接使用，实际为：" + note);
    }

    @Test
    @DisplayName("响应体片段截断应保留可读信息且不超长")
    void shouldSummarizeBodySafely() throws Exception {
        Method m = method("summarizeBody", String.class);

        assertEquals("(空响应体)", m.invoke(service(), (Object) null));
        assertEquals("(空响应体)", m.invoke(service(), "   "));
        assertEquals("ok", m.invoke(service(), "ok"));

        String longBody = "x".repeat(500);
        String summarized = (String) m.invoke(service(), longBody);
        assertTrue(summarized.length() < 250, "超长响应体应被截断，实际长度：" + summarized.length());
        assertTrue(summarized.endsWith("…"), "截断后应有省略标记");
    }

    @Test
    @DisplayName("清单拉取结果应区分成功与失败，失败必须带原因")
    void shouldDistinguishModelListSuccessAndFailure() throws Exception {
        Class<?> resultType = Class.forName("org.example.service.LLMService$ModelListResult");
        Method ok = resultType.getDeclaredMethod("ok", java.util.List.class);
        ok.setAccessible(true);
        Method fail = resultType.getDeclaredMethod("fail", String.class, String.class);
        fail.setAccessible(true);

        Object success = ok.invoke(null, java.util.List.of("ernie-5.5-flash-preview"));
        assertEquals(1, ((java.util.List<?>) resultType.getMethod("models").invoke(success)).size());
        assertNull(resultType.getMethod("errorCode").invoke(success));

        Object failure = fail.invoke(null, "MODEL_LIST_HTTP_429", "清单接口返回 HTTP 429");
        assertEquals(0, ((java.util.List<?>) resultType.getMethod("models").invoke(failure)).size());
        assertEquals("MODEL_LIST_HTTP_429", resultType.getMethod("errorCode").invoke(failure));
        assertEquals("清单接口返回 HTTP 429", resultType.getMethod("detail").invoke(failure));
    }

    @Test
    @DisplayName("清单失败码应能区分限流、超时、连接失败与格式异常")
    void shouldUseDistinctListErrorCodes() throws Exception {
        Class<?> resultType = Class.forName("org.example.service.LLMService$ModelListResult");
        Method fail = resultType.getDeclaredMethod("fail", String.class, String.class);
        fail.setAccessible(true);

        // 这些码各自对应不同的处置动作，不能互相混用
        String[] codes = {"MODEL_LIST_HTTP_429", "MODEL_LIST_TIMEOUT",
                "MODEL_LIST_CONNECT_FAILED", "MODEL_LIST_BAD_FORMAT", "NO_MODEL_LIST"};
        for (String code : codes) {
            Object r = fail.invoke(null, code, "detail-" + code);
            assertEquals(code, resultType.getMethod("errorCode").invoke(r),
                    "失败码应原样透出，便于按码定位处置动作");
        }
    }

    @Test
    @DisplayName("降级摘要仍需保持完整字段结构，不得因健康检查改造而退化")
    void degradedSummaryKeepsStructure() throws Exception {
        String json = (String) method("buildDegradedSummary", String.class, String.class)
                .invoke(service(), "要先去二楼抽血，下午三点拿结果，别吃油腻的", "account_overdue");

        JSONObject o = new JSONObject(json);
        assertTrue(o.optBoolean("_degraded"));
        assertNotNull(o.optJSONArray("todos"));
        assertTrue(o.optJSONArray("todos").length() > 0, "降级摘要应仍能抽出待办");
        assertFalse(o.optString("place").isBlank(), "降级摘要应仍能抽出地点");
    }

    @Test
    @DisplayName("摘要调用失败时，降级原因应带上真实错误码而不是只有 HTTP 状态码")
    void degradedReasonShouldCarryRealErrorCode() throws Exception {
        // 403 既可能是欠费也可能是鉴权失败，只报 "HTTP 403" 无法指导排查
        String[] explained = (String[]) method("explainHttpFailure", int.class, String.class)
                .invoke(service(), 403,
                        "{\"error\":{\"code\":\"account_overdue\",\"message\":\"Access denied due to overdue account\"}}");

        assertEquals("account_overdue", explained[1]);
        assertTrue(explained[0].contains("欠费"),
                "降级原因应说明是欠费，实际为：" + explained[0]);
        assertFalse(explained[0].startsWith("HTTP "),
                "不应退化成只有 HTTP 状态码：" + explained[0]);
    }

    @Test
    @DisplayName("解析失败时不得吞掉错误信息")
    void shouldNotSwallowNonJsonErrorBody() throws Exception {
        String[] explained = (String[]) method("explainHttpFailure", int.class, String.class)
                .invoke(service(), 502, "<html>Bad Gateway</html>");

        assertNotNull(explained[0]);
        assertFalse(explained[0].isBlank());
        assertEquals("502", explained[1]);
    }
}
