package org.example.service;

import org.example.config.ModelProvider;
import org.example.config.QianfanConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模型候选链的单元测试。
 *
 * 背景（2026-12-08 实测）：千帆账号欠费时，账号内 17 个对话模型全部返回
 * account_overdue，唯独免费额度池里的 ernie-light-dt-1.0 仍可调用。
 * 候选链的作用就是让主模型不可用时自动切过去，模型路径不必等充值。
 */
class ModelFallbackTest {

    private LLMService serviceWith(String model, String... fallbacks) {
        QianfanConfig config = new QianfanConfig();
        config.setModel(model);
        config.setFallbackModels(Arrays.asList(fallbacks));
        return new LLMService(config);
    }

    @SuppressWarnings("unchecked")
    private List<String> candidates(LLMService service) throws Exception {
        Method m = LLMService.class.getDeclaredMethod("modelCandidates");
        m.setAccessible(true);
        return (List<String>) m.invoke(service);
    }

    @Test
    @DisplayName("候选链：主模型在前，备用模型依次在后")
    void shouldOrderPrimaryFirst() throws Exception {
        List<String> list = candidates(serviceWith("ernie-5.5-flash-preview", "ernie-light-dt-1.0"));

        assertEquals(2, list.size());
        assertEquals("ernie-5.5-flash-preview", list.get(0), "主模型必须排第一，额度恢复后才会优先用它");
        assertEquals("ernie-light-dt-1.0", list.get(1));
    }

    @Test
    @DisplayName("候选链：与主模型同名的备用项不应重复出现")
    void shouldNotDuplicatePrimary() throws Exception {
        List<String> list = candidates(serviceWith("ernie-light-dt-1.0", "ernie-light-dt-1.0", " ernie-light-dt-1.0 "));

        assertEquals(1, list.size(), "重复的备用模型只会多打一次无用的上游请求：" + list);
        assertEquals("ernie-light-dt-1.0", list.get(0));
    }

    @Test
    @DisplayName("候选链：空白项被忽略，不产生空字符串候选")
    void shouldSkipBlankEntries() throws Exception {
        List<String> list = candidates(serviceWith("ernie-5.5-flash-preview", "", "   ", "ernie-light-dt-1.0"));

        assertEquals(2, list.size(), "空候选会让请求体里的 model 变成空串：" + list);
        assertTrue(list.stream().noneMatch(s -> s.isBlank()));
    }

    @Test
    @DisplayName("候选链：未配置备用模型时只有主模型，不影响原有行为")
    void shouldFallBackToPrimaryOnly() throws Exception {
        List<String> list = candidates(serviceWith("ernie-5.5-flash-preview"));

        assertEquals(1, list.size());
        assertEquals("ernie-5.5-flash-preview", list.get(0));
    }

    @Test
    @DisplayName("候选链：主模型为空时仍要有可用候选，不能发出 model 为空的请求")
    void shouldAlwaysHaveCandidate() throws Exception {
        List<String> list = candidates(serviceWith("  ", "ernie-light-dt-1.0"));

        assertEquals(1, list.size());
        assertEquals("ernie-light-dt-1.0", list.get(0));
    }

    @Test
    @DisplayName("熔断：冷却期内应判定为上游不可用，不去打上游")
    void shouldBlockUpstreamDuringCooldown() throws Exception {
        LLMService service = serviceWith("ernie-5.5-flash-preview", "ernie-light-dt-1.0");

        Method open = LLMService.class.getDeclaredMethod("openCircuit");
        open.setAccessible(true);
        open.invoke(service);

        Method blocked = LLMService.class.getDeclaredMethod("isUpstreamBlocked");
        blocked.setAccessible(true);
        assertTrue((Boolean) blocked.invoke(service), "熔断打开后应判定上游不可用");
    }

    @Test
    @DisplayName("熔断：关闭熔断后应恢复调用上游")
    void shouldResumeAfterCircuitClosed() throws Exception {
        LLMService service = serviceWith("ernie-5.5-flash-preview");

        Method open = LLMService.class.getDeclaredMethod("openCircuit");
        open.setAccessible(true);
        open.invoke(service);
        Method close = LLMService.class.getDeclaredMethod("closeCircuit");
        close.setAccessible(true);
        close.invoke(service);

        Method blocked = LLMService.class.getDeclaredMethod("isUpstreamBlocked");
        blocked.setAccessible(true);
        assertEquals(false, blocked.invoke(service), "关闭熔断后应恢复上游调用");
    }

    @Test
    @DisplayName("熔断：熔断异常不应被当作瞬时故障重试")
    void shouldNotRetryCircuitBreakerException() throws Exception {
        LLMService service = serviceWith("ernie-5.5-flash-preview");

        Method retryable = LLMService.class.getDeclaredMethod("isRetryable", Exception.class);
        retryable.setAccessible(true);
        boolean result = (Boolean) retryable.invoke(service,
                new IllegalStateException("上游服务暂时不可用（熔断冷却中）"));

        assertEquals(false, result, "熔断是确定性状态，重试只会拖慢降级");
    }

    // ==================== 多供应商容灾 ====================

    private LLMService serviceWithProviders (ModelProvider... extras) {
        QianfanConfig config = new QianfanConfig();
        config.setModel("ernie-5.5-flash-preview");
        config.setApiKey("qianfan-key");
        config.setBaseUrl("https://qianfan.baidubce.com/v2/chat/completions");
        config.setProviders(Arrays.asList(extras));
        return new LLMService(config);
    }

    private ModelProvider provider (String name, String key, String model) {
        ModelProvider p = new ModelProvider();
        p.setName(name);
        p.setBaseUrl("https://example.com/v1/chat/completions");
        p.setApiKey(key);
        p.setModel(model);
        return p;
    }

    @SuppressWarnings("unchecked")
    private List<Object> endpoints (LLMService service) throws Exception {
        Method m = LLMService.class.getDeclaredMethod("providerCandidates");
        m.setAccessible(true);
        return (List<Object>) m.invoke(service);
    }

    @Test
    @DisplayName("多供应商：主供应商在前，备用供应商依次在后")
    void shouldOrderProviders() throws Exception {
        List<Object> eps = endpoints(serviceWithProviders(
                provider("讯飞星火", "xf-key", "lite"),
                provider("智谱GLM", "glm-key", "glm-4-flash")));

        assertEquals(3, eps.size(), "三家供应商都应进入候选：" + eps.size());
        assertEquals("百度千帆", nameOf(eps.get(0)), "主供应商必须排第一");
        assertEquals("讯飞星火", nameOf(eps.get(1)));
        assertEquals("智谱GLM", nameOf(eps.get(2)));
    }

    @Test
    @DisplayName("多供应商：没填 Key 的供应商被跳过，不影响其他供应商")
    void shouldSkipUnconfiguredProvider() throws Exception {
        List<Object> eps = endpoints(serviceWithProviders(
                provider("讯飞星火", "", "lite"),
                provider("智谱GLM", "glm-key", "glm-4-flash")));

        assertEquals(2, eps.size(), "空 Key 的供应商应被跳过：" + eps.size());
        assertEquals("百度千帆", nameOf(eps.get(0)));
        assertEquals("智谱GLM", nameOf(eps.get(1)));
    }

    @Test
    @DisplayName("多供应商：主供应商没配 Key 时，备用供应商仍可承载模型路径")
    void shouldWorkWithoutPrimaryProvider() throws Exception {
        QianfanConfig config = new QianfanConfig();
        config.setApiKey("");
        config.setModel("ernie-5.5-flash-preview");
        config.setProviders(Arrays.asList(provider("讯飞星火", "xf-key", "lite")));
        LLMService service = new LLMService(config);

        Method noProvider = LLMService.class.getDeclaredMethod("noProviderConfigured");
        noProvider.setAccessible(true);
        assertEquals(false, noProvider.invoke(service),
                "主供应商缺 Key 但有备用供应商时，不该判定为「完全没配」");

        assertEquals(1, endpoints(service).size());
    }

    @Test
    @DisplayName("多供应商：一个都没配才算完全不可用")
    void shouldDetectNoProviderAtAll() throws Exception {
        QianfanConfig config = new QianfanConfig();
        config.setApiKey("");
        config.setProviders(new java.util.ArrayList<>());
        LLMService service = new LLMService(config);

        Method noProvider = LLMService.class.getDeclaredMethod("noProviderConfigured");
        noProvider.setAccessible(true);
        assertEquals(true, noProvider.invoke(service));
    }

    @Test
    @DisplayName("多供应商：某个供应商的模型候选链去重且忽略空白")
    void shouldBuildModelChainPerProvider() throws Exception {
        ModelProvider p = provider("讯飞星火", "xf-key", "lite");
        p.setFallbackModels(Arrays.asList("lite", "  ", "lite-plus"));
        LLMService service = serviceWithProviders(p);

        Method modelsOf = LLMService.class.getDeclaredMethod("modelsOf", LLMService.Endpoint.class);
        modelsOf.setAccessible(true);
        Object ep = endpoints(service).get(1);
        @SuppressWarnings("unchecked")
        List<String> models = (List<String>) modelsOf.invoke(service, ep);

        assertEquals(Arrays.asList("lite", "lite-plus"), models);
    }

    /** 反射读取内部记录的第一个字段（供应商名称） */
    private String nameOf (Object endpoint) {
        try {
            java.lang.reflect.Field f = endpoint.getClass().getDeclaredField("name");
            f.setAccessible(true);
            return String.valueOf(f.get(endpoint));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
