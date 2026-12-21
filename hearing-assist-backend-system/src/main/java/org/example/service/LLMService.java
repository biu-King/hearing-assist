package org.example.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.config.ModelProvider;
import org.example.config.QianfanConfig;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 大模型结构化摘要服务。
 * 调用百度千帆的文心一言（ERNIE）模型，把 ASR 转写文本提取为
 * {summary, time, place, key_request, todos, reply_suggestions} 结构化 JSON。
 *
 * 使用 Java 17 自带的 java.net.http.HttpClient，不引入额外依赖。
 *
 * 稳定性设计（阶段四）：
 *   1. 显式超时：连接 5s、读取 20s，避免云端异常时线程长期挂起；
 *   2. 瞬时故障重试：仅对超时/网络类错误重试 1 次（共 2 次尝试）；
 *   3. 降级兜底：全部失败时不再返回「摘要失败」字符串（那会让前端 JSON 解析失败、
 *      整条结果作废），而是返回一份本地构造的降级摘要，标记 _degraded=true，
 *      保证「语音识别原文」这一核心价值不受影响；
 *   4. 输出归一化：把模型返回内容解析后再序列化，顺带剥离 markdown 代码块围栏，
 *      确保返回的一定是合法 JSON。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LLMService {

    /** 千帆 v2 OpenAI 兼容端点（可在 application.yml 的 baidu.llm.base-url 覆盖） */
    private static final String DEFAULT_API_URL = "https://qianfan.baidubce.com/v2/chat/completions";

    /** 系统提示词：约束输出为纯 JSON */
    private static final String SYSTEM_PROMPT =
            "你是一个听障人士辅助沟通助手。用户会给你一段对话的语音转写文本。"
            + "请提取核心信息，以JSON格式返回，必须包含以下字段："
            + "summary(50字摘要), time(时间), place(地点), person(人物，如医生、店员、工作人员，没有则为空字符串), "
            + "key_request(核心诉求), todos(待办事项数组), reply_suggestions(回复建议数组)。"
            + "只返回纯JSON，不要包含markdown代码块标记。";

    /** 建连超时：5 秒 */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    /** 读超时：20 秒。文心模型正常响应在数秒内，超过即判无响应并降级 */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(20);

    /**
     * 课堂笔记等大 JSON 生成的单次读超时：45 秒。
     * 实测 glm-4-flash 生成 7 段结构化笔记需要 20–40 秒，全局 20s 预算会误杀；
     * 45s 低于前端 axios 60s 超时，留足网络与 JSON 解析余量。
     */
    private static final Duration STUDY_NOTES_TIMEOUT = Duration.ofSeconds(45);

    /** 课堂问答（短答案 + 原文引用）单次读超时：30 秒，低于前端 45s 预算 */
    private static final Duration STUDY_ASK_TIMEOUT = Duration.ofSeconds(30);

    /** 总尝试次数：首次 + 1 次重试，仅针对超时/网络类瞬时故障 */
    private static final int MAX_ATTEMPTS = 2;

    /**
     * 上游熔断冷却期（毫秒）。
     *
     * 候选模型全部失败后，冷却期内直接走降级，不再打上游。
     * 动机很实际：账号欠费时每次交互都会白白打两次上游才降级，
     * 既拖慢响应，又给已经出问题的服务继续加压。
     * 冷却结束后自动恢复尝试；任一模型调用成功会立刻解除熔断。
     */
    private static final long CIRCUIT_COOLDOWN_MS = 60_000L;

    /** 熔断截止时间戳；0 表示未熔断。用原子类型保证多线程下安全 */
    private final java.util.concurrent.atomic.AtomicLong circuitOpenUntil =
            new java.util.concurrent.atomic.AtomicLong(0L);

    /** 上游是否处于熔断冷却期 */
    private boolean isUpstreamBlocked() {
        return System.currentTimeMillis() < circuitOpenUntil.get();
    }

    /** 打开熔断：冷却期内不再打上游 */
    private void openCircuit() {
        circuitOpenUntil.set(System.currentTimeMillis() + CIRCUIT_COOLDOWN_MS);
    }

    /** 关闭熔断：任一模型调用成功后立刻恢复 */
    private void closeCircuit() {
        circuitOpenUntil.set(0L);
    }

    /**
     * 熔断剩余毫秒。
     *
     * 暴露出来是为了让运维能回答「为什么这次没调模型」——
     * 熔断是正常保护机制，但静默的熔断和静默的故障在日志里长得一样。
     */
    private long circuitRemainingMs() {
        long remain = circuitOpenUntil.get() - System.currentTimeMillis();
        return remain > 0 ? remain : 0L;
    }

    /** 配置类注入 */
    private final QianfanConfig qianfanConfig;

    /**
     * 复用的 HttpClient 单例：连接超时 5s，使用默认 HTTP/2。
     */
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    /**
     * 把转写文本送入文心一言，返回结构化 JSON 字符串（不带词表约束）。
     *
     * @param transcript ASR 转写文本
     * @return 一定是合法 JSON 字符串。正常为模型结果；
     *         密钥未配置时返回 _mock=true 的模拟数据；
     *         调用失败时返回 _degraded=true 的降级摘要
     */
    public String summarize(String transcript) {
        return summarize(transcript, null);
    }

    /**
     * 带专有名词词表约束的摘要（M2 第二级纠错）。
     * 词表片段由 TermCorrectionService 生成，追加到系统提示词末尾，
     * 要求模型只替换词表内的同音误写，不得改写其他内容。
     *
     * @param transcript      ASR 转写文本（已经过第一级确定性纠错）
     * @param termConstraint 词表约束提示词片段，可为 null
     * @return 合法 JSON 字符串
     */
    public String summarize(String transcript, String termConstraint) {
        String effectivePrompt = (termConstraint == null || termConstraint.isBlank())
                ? SYSTEM_PROMPT : SYSTEM_PROMPT + termConstraint;
        return summarizeWithPrompt(transcript, effectivePrompt);
    }

    /**
     * 会话级三段式摘要（M1）。
     * 把一次沟通的全部轮次按时间拼接后交给模型，输出
     * {process, conclusions, pending} 三段结构。
     *
     * @param joinedTranscript 形如 "第1轮：...\n第2轮：..." 的多轮文本
     * @return 合法 JSON 字符串；失败时返回降级三段摘要
     */
    public String summarizeConversation(String joinedTranscript) {
        // 空输入直接拒绝：既避免一次无意义的上游请求，
        // 也避免把「空内容」误报成「摘要不可用」的降级结果。
        if (joinedTranscript == null || joinedTranscript.isBlank()) {
            log.info("会话级摘要输入为空，跳过上游调用");
            return emptyConversationSummary();
        }
        String prompt = "你是一个听障人士辅助沟通助手。下面是一次完整面对面沟通的多轮记录。"
                + "请从整体视角总结，以JSON格式返回，必须包含以下字段："
                + "process(本次沟通过程，100字以内), conclusions(达成的结论数组), "
                + "pending(遗留事项数组)。只返回纯JSON，不要包含markdown代码块标记。";
        String content;
        try {
            content = callWithCandidateFallback(joinedTranscript, prompt);
            JSONObject parsed = parseJsonSafely(content);
            if (parsed != null) return parsed.toString();
        } catch (Exception e) {
            log.warn("会话级摘要调用失败，返回降级结果: {}", describeError(e));
        }
        JSONObject degraded = new JSONObject();
        degraded.put("process", "会话摘要暂不可用，请查阅各轮沟通记录。");
        degraded.put("conclusions", new JSONArray());
        degraded.put("pending", new JSONArray());
        degraded.put("_degraded", true);
        return degraded.toString();
    }

    /**
     * 空会话的占位摘要。
     *
     * 结构与正常的三段式摘要一致（process/conclusions/pending），
     * 用 _empty 标记区分「本来就没有内容」与「调用失败导致的降级」。
     *
     * @return 合法 JSON 字符串
     */
    private String emptyConversationSummary() {
        JSONObject o = new JSONObject();
        o.put("process", "本次会话没有产生沟通内容。");
        o.put("conclusions", new JSONArray());
        o.put("pending", new JSONArray());
        o.put("_empty", true);
        return o.toString();
    }

    /**
     * 判断一次失败是否值得重试。
     *
     * 只有瞬时故障（超时、连接中断）重试才可能成功。
     * 账号欠费、模型未开通、密钥失效这类配置/账号级错误每次重试结果必然相同，
     * 重试只会让用户多等一倍时间、给上游多一次无意义的请求。
     *
     * 这是纯函数：同样输入永远得到同样判断，便于单测钉死边界。
     */
    private boolean isRetryable(Exception e) {
        if (e instanceof java.net.http.HttpTimeoutException) return true;
        if (e instanceof java.net.ConnectException) return true;
        String msg = e.getMessage();
        if (msg == null || msg.isBlank()) return false;
        String lower = msg.toLowerCase();
        for (String deterministic : new String[]{
                "account_overdue", "invalid_model", "invalid_token", "invalid_api_key",
                "access_denied", "unauthorized", "401", "403", "熔断"
        }) {
            if (lower.contains(deterministic)) return false;
        }
        return true;
    }

    /**
     * 运行时的一个供应商端点。
     *
     * 主供应商由顶层配置字段（api-key/model/base-url）构造，
     * 备用供应商来自配置项 baidu.llm.providers。
     *
     * 包级可见是为了让单元测试能直接断言端点内容。
     */
    record Endpoint(String name, String baseUrl, String apiKey,
                    String model, List<String> fallbacks) {
    }

    /**
     * 供应商候选链：主供应商在前，配置的备用供应商依次在后。
     *
     * 各家供应商的额度账本互相独立——千帆欠费不影响讯飞星火、智谱 GLM。
     * 只要有一家可用，模型路径就还活着，不必等任何一家充值。
     * 没有填 API Key 的供应商条目会被跳过，所以示例可以安全留在配置里。
     */
    private List<Endpoint> providerCandidates() {
        List<Endpoint> list = new ArrayList<>();
        String primaryKey = qianfanConfig.getApiKey();
        if (primaryKey != null && !primaryKey.isBlank()) {
            list.add(new Endpoint(
                    resolveProviderName(qianfanConfig.getBaseUrl()),
                    qianfanConfig.getBaseUrl(),
                    primaryKey,
                    qianfanConfig.getModel(),
                    qianfanConfig.getFallbackModels()));
        }
        List<ModelProvider> extra = qianfanConfig.getProviders();
        if (extra != null) {
            for (ModelProvider p : extra) {
                if (p == null || !p.isConfigured()) continue;
                String name = (p.getName() == null || p.getName().isBlank())
                        ? resolveProviderName(p.getBaseUrl()) : p.getName();
                list.add(new Endpoint(name, p.getBaseUrl(), p.getApiKey(),
                        p.getModel(), p.getFallbackModels()));
            }
        }
        appendSiliconFlowSlot(list);
        return list;
    }

    /**
     * 硅基流动（SiliconFlow）第二供应商容灾槽，纯环境变量驱动。
     *
     * 背景：application.yml 被 .gitignore/.dockerignore 排除、不进镜像，
     * 生产配置全部来自 Deployment 环境变量，因此 yml 里的 providers 条目在线上不存在。
     * 这里直接识别 SILICONFLOW_API_KEY（兼容 LLM_P4_KEY）：
     *  - 未配置：不加入候选链，完全休眠，现网行为零变化；
     *  - 已配置：作为候选链最后一位，主供应商确定性失败时自动接管。
     * 可选 LLM_P4_BASE_URL / LLM_P4_MODEL 覆盖默认端点与免费模型。
     */
    private void appendSiliconFlowSlot(List<Endpoint> list) {
        String key = firstEnv("SILICONFLOW_API_KEY", "LLM_P4_KEY");
        if (key == null || key.isBlank()) return;
        boolean already = list.stream().anyMatch(ep -> ep.baseUrl() != null && ep.baseUrl().contains("siliconflow.cn"));
        if (already) return;
        String baseUrl = envOrDefault("LLM_P4_BASE_URL", "https://api.siliconflow.cn/v1/chat/completions");
        String model = envOrDefault("LLM_P4_MODEL", "Qwen/Qwen2.5-7B-Instruct");
        list.add(new Endpoint("硅基流动", baseUrl.trim(), key.trim(), model.trim(), List.of()));
    }

    /** 按顺序读取环境变量，返回第一个非空白值；都没有则 null。 */
    private static String firstEnv(String... names) {
        if (names == null) return null;
        for (String name : names) {
            if (name == null) continue;
            String v = System.getenv(name);
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }

    /** 读取单个环境变量，缺失或空白时返回默认值。 */
    private static String envOrDefault(String name, String defaultValue) {
        String v = System.getenv(name);
        return (v == null || v.isBlank()) ? defaultValue : v;
    }

    /**
     * 某个供应商的模型候选链：主模型 + 该供应商自己的备用模型。
     */
    private List<String> modelsOf (Endpoint ep) {
        List<String> list = new ArrayList<>();
        if (ep.model() != null && !ep.model().isBlank()) list.add(ep.model().trim());
        if (ep.fallbacks() != null) {
            for (String fb : ep.fallbacks()) {
                if (fb == null) continue;
                String name = fb.trim();
                if (!name.isBlank() && !list.contains(name)) list.add(name);
            }
        }
        return list;
    }

    /**
     * 模型候选链：主模型 + 备用模型（配置项 baidu.llm.fallback-models）。
     *
     * 为什么要候选链而不是固定一个模型：千帆账号的额度是按模型计费的，
     * 主模型欠费时账号内绝大多数模型会一起返回 account_overdue，
     * 但免费额度池里的模型（实测 ernie-light-dt-1.0）不受影响。
     * 有了候选链，模型路径在欠费状态下依然能跑，不必等充值。
     *
     * 主模型排在最前，额度恢复后自动回到主模型，无需改配置。
     */
    private List<String> modelCandidates() {
        List<String> list = new ArrayList<>();
        String primary = qianfanConfig.getModel();
        if (primary != null && !primary.isBlank()) list.add(primary.trim());
        List<String> fallbacks = qianfanConfig.getFallbackModels();
        if (fallbacks != null) {
            for (String fb : fallbacks) {
                if (fb == null) continue;
                String name = fb.trim();
                if (!name.isBlank() && !list.contains(name)) list.add(name);
            }
        }
        if (list.isEmpty()) list.add("ernie-5.5-flash-preview");
        return list;
    }

    /**
     * 全部候选（跨供应商），供运维接口展示「该开通/配置哪个模型才能恢复」。
     * 形如「百度千帆:ernie-5.5-flash-preview」。
     */
    private List<String> allCandidates() {
        List<String> list = new ArrayList<>();
        for (Endpoint ep : providerCandidates()) {
            for (String model : modelsOf(ep)) {
                list.add(ep.name() + ":" + model);
            }
        }
        if (list.isEmpty()) list.addAll(modelCandidates());
        return list;
    }

    /**
     * 按候选链调用一次模型，返回模型原始输出。
     *
     * 依次尝试各供应商的各候选模型，任一成功即返回其输出；
     * 全部失败时抛出最后一个异常，由调用方决定如何降级。
     * 瞬时故障在同一个模型上按 MAX_ATTEMPTS 重试，
     * 确定性失败（欠费 / 模型不可用）立即换下一个模型或供应商。
     */
    private String callWithCandidateFallback(String transcript, String systemPrompt) throws Exception {
        if (isUpstreamBlocked()) {
            throw new IllegalStateException("上游服务暂时不可用（熔断冷却中）");
        }
        Exception lastError = null;
        for (Endpoint ep : providerCandidates()) {
            for (String model : modelsOf(ep)) {
                for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                    try {
                        String content = callErnieWithPrompt(transcript, systemPrompt, ep, model);
                        closeCircuit();
                        return content;
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw ie;
                    } catch (Exception e) {
                        lastError = e;
                        if (!isRetryable(e)) break;
                    }
                }
            }
        }
        // 候选模型全部失败：打开熔断，冷却期内不再白打上游
        openCircuit();
        throw lastError == null ? new IllegalStateException("模型调用失败") : lastError;
    }

    /**
     * 课堂学习类重生成专用调用：只请求主供应商的主模型一次，使用更长的单次读超时，
     * 不做重试与候选链遍历。
     *
     * 为什么不走 {@link #callWithCandidateFallback}：笔记生成输出大、耗时长（实测 20–40s），
     * 若仍按「每候选 20s × 重试 2 次 × 多供应商候选」执行，总耗时会轻松突破前端 60s 预算，
     * 且在同一供应商端点上切换不兼容的模型名只会快速得到确定性错误。
     *
     * 熔断策略：本方法尊重已有熔断（冷却中快速失败走规则降级），但自己失败时<strong>不打开</strong>
     * 全局熔断——长生成超时多为输出长或上游排队，不等于账号欠费类供应商故障，
     * 不应让一次慢笔记把仅需 2–3s 的本课问答与表达预测一并连坐。
     */
    private String callPrimaryOnce(String transcript, String systemPrompt, Duration requestTimeout) throws Exception {
        if (isUpstreamBlocked()) {
            throw new IllegalStateException("上游服务暂时不可用（熔断冷却中）");
        }
        List<Endpoint> endpoints = providerCandidates();
        if (endpoints.isEmpty()) {
            throw new IllegalStateException("未配置可用的大模型供应商");
        }
        Endpoint primary = endpoints.get(0);
        List<String> models = modelsOf(primary);
        if (models.isEmpty()) {
            throw new IllegalStateException("主供应商未配置模型");
        }
        String content = callErnieWithPrompt(transcript, systemPrompt, primary, models.get(0), requestTimeout);
        closeCircuit();
        return content;
    }

    /** 内部统一入口：用指定提示词走完整链路（占位符判断 + 重试 + 降级） */
    private String summarizeWithPrompt(String transcript, String prompt) {
        if (noProviderConfigured()) {
            return buildMockSummary(transcript);
        }
        if (isUpstreamBlocked()) {
            log.info("上游处于熔断冷却期，跳过调用直接降级");
            return buildDegradedSummary(transcript, "上游服务暂时不可用");
        }
        String lastError = null;
        // 最外层遍历供应商，再遍历该供应商的模型候选链：
        // 主模型不可用时自动切到备用模型，供应商额度耗尽时自动切到另一家供应商。
        // 最内层是原有的重试策略——三条链路的失败处置互不影响。
        for (Endpoint ep : providerCandidates()) {
            for (String model : modelsOf(ep)) {
                for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                    try {
                        String content = callErnieWithPrompt(transcript, prompt, ep, model);
                        JSONObject parsed = parseJsonSafely(content);
                        if (parsed != null) {
                            closeCircuit();
                            return parsed.toString();
                        }
                        lastError = "模型返回内容不是合法 JSON";
                        // 格式错误重试一次可能拿到正确 JSON，保留重试
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return buildDegradedSummary(transcript, lastError);
                    } catch (Exception e) {
                        lastError = describeError(e);
                        // 确定性失败（欠费、模型不可用）不再在本模型上重试，
                        // 跳出内层循环，换下一个模型或供应商。
                        if (!isRetryable(e)) break;
                    }
                }
            }
        }
        // 候选模型全部失败：打开熔断，冷却期内不再白打上游
        openCircuit();
        log.error("文心一言摘要失败，返回降级摘要。最后错误：{}", lastError);
        return buildDegradedSummary(transcript, lastError);
    }

    /**
     * 真正发起一次大模型调用，使用自定义系统提示词。
     */
    private String callErnieWithPrompt(String transcript, String systemPrompt) throws Exception {
        return callErnieWithPrompt(transcript, systemPrompt, null, qianfanConfig.getModel());
    }

    /**
     * 以指定供应商与模型发起一次大模型调用。
     *
     * @param endpoint 供应商端点；为 null 时用配置里的主供应商
     * @param model    本次使用的模型标识（候选链中的某一个）
     */
    private String callErnieWithPrompt(String transcript, String systemPrompt,
                                       Endpoint endpoint, String model) throws Exception {
        return callErnieWithPrompt(transcript, systemPrompt, endpoint, model, READ_TIMEOUT);
    }

    /**
     * 以指定供应商、模型与单次请求超时发起一次大模型调用。
     *
     * @param requestTimeout 本次 HTTP 请求的整体超时；轻量调用用 {@link #READ_TIMEOUT}，
     *                       课堂笔记等大生成使用更长的专用预算
     */
    private String callErnieWithPrompt(String transcript, String systemPrompt,
                                       Endpoint endpoint, String model, Duration requestTimeout) throws Exception {
        String apiUrl = endpoint != null ? endpoint.baseUrl() : qianfanConfig.getBaseUrl();
        String apiKey = endpoint != null ? endpoint.apiKey() : qianfanConfig.getApiKey();
        if (apiUrl == null || apiUrl.isBlank()) apiUrl = DEFAULT_API_URL;
        JSONObject requestBody = new JSONObject();
        requestBody.put("model", model);
        requestBody.put("temperature", 0.3);
        // 约束上游按提示词里的字段结构输出 JSON。
        // 没有它，模型可能自造字段名（如把「时间」写成 appointment_time），
        // 下游按固定字段取值就会全部落空。
        if (qianfanConfig.isJsonMode()) {
            JSONObject responseFormat = new JSONObject();
            responseFormat.put("type", "json_object");
            requestBody.put("response_format", responseFormat);
        }

        JSONArray messages = new JSONArray();
        JSONObject systemMsg = new JSONObject();
        systemMsg.put("role", "system");
        systemMsg.put("content", systemPrompt);
        messages.put(systemMsg);
        JSONObject userMsg = new JSONObject();
        userMsg.put("role", "user");
        userMsg.put("content", transcript == null ? "" : transcript);
        messages.put(userMsg);
        requestBody.put("messages", messages);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                .timeout(requestTimeout)
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            // 解析上游返回的真实错误码（如 account_overdue / invalid_model），
            // 而不是只报 HTTP 状态码——403 既可能是欠费也可能是鉴权失败，
            // 两者处置方式完全不同，降级原因必须准确才能指导排查。
            String[] explained = explainHttpFailure(response.statusCode(), response.body());
            // 把原始错误码一并带进异常消息，供 isRetryable 判断能否重试。
            // 只带中文原因会丢失 account_overdue / invalid_model 这些判定依据，
            // 导致确定性失败仍被重试一次。
            throw new IllegalStateException(explained[0] + " [" + explained[1] + "]");
        }
        JSONObject respJson = new JSONObject(response.body());
        JSONArray choices = respJson.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new IllegalStateException("返回 choices 为空");
        JSONObject message = choices.getJSONObject(0).optJSONObject("message");
        if (message == null) throw new IllegalStateException("返回 message 为空");
        String content = message.optString("content", "");
        if (content.isBlank()) throw new IllegalStateException("返回 content 为空");
        return content;
    }

    /**
     * 宽松解析 JSON：先直解析，失败再剥离 markdown 代码块围栏后重试。
     *
     * @return 解析成功返回 JSONObject，失败返回 null
     */
    private JSONObject parseJsonSafely(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        JSONObject direct = tryParse(content);
        if (direct != null) {
            return direct;
        }
        return tryParse(stripCodeFence(content));
    }

    /** 尝试解析为 JSONObject，失败静默返回 null */
    private JSONObject tryParse(String s) {
        try {
            return new JSONObject(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 剥离 markdown 代码块围栏。
     * 模型偶尔无视「不要 markdown」的约束返回 ```json ... ```，
     * 这里做一次兜底清洗，避免因格式问题白白降级。
     */
    private String stripCodeFence(String raw) {
        String s = raw.trim();
        if (!s.startsWith("```")) {
            return s;
        }
        int firstNewline = s.indexOf('\n');
        if (firstNewline > 0) {
            s = s.substring(firstNewline + 1);
        }
        int lastFence = s.lastIndexOf("```");
        if (lastFence >= 0) {
            s = s.substring(0, lastFence);
        }
        return s.trim();
    }

    /**
     * 把异常翻译成一句便于排查的中文描述。
     */
    private String describeError(Exception e) {
        if (e instanceof HttpTimeoutException) {
            // 不同调用链使用不同超时预算（轻量 20s / 笔记 45s / 问答 30s），文案不写死秒数
            return "大模型响应超时（超过本次请求时限）";
        }
        if (e instanceof ConnectException) {
            return "无法连接大模型服务";
        }
        String msg = e.getMessage();
        return (msg == null || msg.isBlank()) ? e.getClass().getSimpleName() : msg;
    }

    /**
     * 判断配置中的 API Key 是否仍为占位符。
     * 同时兼容 null、空字符串、纯空白等异常情况。
     */
    private boolean isPlaceholderKey() {
        String k = qianfanConfig.getApiKey();
        return k == null || k.isBlank() || "YOUR_QIANFAN_API_KEY".equals(k.trim());
    }

    /**
     * 是否完全没有可用的供应商配置。
     *
     * 注意不能只看主供应商：主供应商没配 Key，但备用供应商（讯飞星火等）配了，
     * 一样能走模型路径。这时返回模拟数据就是误判。
     */
    private boolean noProviderConfigured () {
        return providerCandidates().isEmpty();
    }

    /**
     * 构造一段与真实文心一言返回结构完全一致的 mock JSON 字符串。
     * 字段 schema 与 SYSTEM_PROMPT 中约定的一致，便于前端无差别切换。
     */
    private String buildMockSummary(String transcript) {
        String safe = transcript == null ? "" : transcript.trim();
        String summary = safe.length() > 50 ? safe.substring(0, 50) + "..." : safe;

        JSONObject mock = new JSONObject();
        mock.put("summary", summary.isEmpty() ? "（无文本输入）" : summary);
        mock.put("time", "今天下午三点");
        mock.put("place", "医院");
        mock.put("person", "医生");
        mock.put("key_request", "前往医院复诊");
        mock.put("todos", new JSONArray().put("下午三点去医院复诊"));
        mock.put("reply_suggestions", new JSONArray()
                .put("好的，我陪您一起去")
                .put("需要我帮您预约出租车吗？"));
        mock.put("_mock", true); // 标记位，便于前端识别当前是模拟数据
        return mock.toString();
    }

    /**
     * 构造降级摘要：大模型不可用时，改用规则抽取兜底。
     *
     * 设计取舍：早期版本只截取前 50 字、其余字段留空，结果在诊室、柜台这类
     * 网络差或凭证受限的场景里，界面等于什么都不给——降级形同虚设。
     * 现改为从原文中「抽取」而不是「生成」：时间、地点、待办都直接摘录原文片段，
     * 不存在编造风险，同时保证无模型时仍有可执行的信息。
     *
     * 仍保留 _degraded 标记，前端提示语与交互不变。
     *
     * @param transcript 识别原文
     * @param reason     降级原因（用于前端提示与日志排查）
     */
    private String buildDegradedSummary(String transcript, String reason) {
        String safe = transcript == null ? "" : transcript.trim();
        String summary = safe.length() > 50 ? safe.substring(0, 50) + "..." : safe;

        String time = extractTime(safe);
        String place = extractPlace(safe);
        String keyRequest = extractKeyRequest(safe);

        JSONObject degraded = new JSONObject();
        degraded.put("summary", summary.isEmpty() ? "（无文本输入）" : summary);
        degraded.put("time", time);
        degraded.put("place", place);
        degraded.put("person", extractPerson(safe));
        degraded.put("key_request", keyRequest);
        degraded.put("todos", extractTodos(safe));
        degraded.put("reply_suggestions", buildDegradedReplies(time, place, keyRequest));
        degraded.put("_degraded", true);
        degraded.put("_degraded_reason", reason == null ? "大模型调用失败" : reason);
        return degraded.toString();
    }

    /**
     * 降级时也给出「我该回什么」。
     *
     * 为什么要补这一段：
     *   本工具的闭环是三件事——对方说了什么、我该回什么、接下来做什么。
     *   降级路径下前两件事都有内容，唯独「我该回什么」是空的：
     *   界面上「可以这样回复」只剩一个标题，像个坏掉的卡片。
     *   而模型不可用恰恰是最需要这套工具的时候（现场信号差、网络差），
     *   把这一环留空，等于在最需要的时候少给了一半帮助。
     *
     * 怎么保证不编造：复述句里的每个成分都来自原文抽取结果，
     * 只是把「听到的」改写成「说回去的」，不新增任何事实。
     *
     * @param time       抽取到的时间
     * @param place      抽取到的地点
     * @param keyRequest 抽取到的核心诉求
     * @return 回复建议数组（至少有一条通用句）
     */
    private JSONArray buildDegradedReplies(String time, String place, String keyRequest) {
        JSONArray arr = new JSONArray();
        List<String> bits = new ArrayList<>();
        if (time != null && !time.isBlank()) bits.add(time);
        String ask = cleanRequest(keyRequest);
        // 诉求里通常已经带了地点（「要去二楼抽个血」），重复说一遍反而啰嗦
        if (place != null && !place.isBlank() && (ask.isEmpty() || !ask.contains(place))) {
            bits.add(place);
        }
        if (!ask.isEmpty()) bits.add(ask);
        if (!bits.isEmpty()) {
            arr.put("好的，我记一下：" + String.join("，", bits) + "，麻烦您确认一下对吗？");
        }
        // 通用句：任何场景都用得上，也给用户一条「我没听清」的正当出口
        arr.put("不好意思，我听力不太好，麻烦您再说一遍，可以吗？");
        arr.put("麻烦您把重要的信息写给我看，谢谢。");
        return arr;
    }

    /**
     * 把抽取到的诉求整理成能直接说出口的样子。
     *
     * 规则剥掉开头的祈使词（「要」「需要」「请」）与结尾标点，
     * 让「要去二楼抽个血」变成「先去二楼抽个血」——
     * 前者是对方的话，后者才是用户要说出去的话。
     */
    private String cleanRequest(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        s = s.replaceFirst("^(要|需要|请|麻烦|得|应该)", "");
        s = s.replaceFirst("[，。；、,;：:\\s]+$", "");
        if (s.isEmpty()) return "";
        return s.length() > 20 ? s.substring(0, 20) : s;
    }

    // ==================== 降级抽取规则 ====================
    // 全部采用「摘录原文片段」的方式，不做任何生成或改写，因此不会引入幻觉。

    /** 时间表达：下午三点、15:30、明天上午、三点半 */
    private static final Pattern TIME_PATTERN = Pattern.compile(
            "(今天|明天|后天|大后天|下周[一二三四五六日天]?|周[一二三四五六日天]|礼拜[一二三四五六日天])?"
                    + "(上午|下午|中午|晚上|早上|凌晨|傍晚)?"
                    + "(\\d{1,2}|[一二三四五六七八九十]{1,3})(点|时|:|：)"
                    + "(半|\\d{1,2}分?)?");

    /** 日期表达：3月5日、12月31号 */
    private static final Pattern DATE_PATTERN = Pattern.compile("\\d{1,2}月\\d{1,2}[日号]");

    /** 地点表达：二楼、门诊三楼、3号窗口、人民广场站、医院/药店/政务大厅等 */
    private static final Pattern PLACE_PATTERN = Pattern.compile(
            "(\\d{1,2}|[一二三四五六七八九十]{1,2})楼"
                    + "|[\\u4e00-\\u9fa5]{2,6}(门诊|急诊|药房|收费处|挂号处|检验科|放射科|超声科|内科|外科|儿科|口腔科|眼科)"
                    + "|\\d{1,3}号(窗口|柜台|诊室)"
                    + "|[\\u4e00-\\u9fa5]{2,5}(站|出口|入口|路口|大门)"
                    + "|[\\u4e00-\\u9fa5]{0,4}(医院|药店|超市|银行|政务大厅|服务大厅|服务台|派出所|社区|学校|公司)");

    /** 人物角色词典：命中即作为「人物」字段的规则抽取结果（不臆测具体人名） */
    private static final Pattern PERSON_PATTERN = Pattern.compile(
            "医生|大夫|护士|药师|店员|老板|工作人员|服务员|司机|师傅|老师|客服|保安|快递员|外卖员|窗口人员");

    /**
     * 抽取人物角色，最多返回两种，用「、」连接。
     * 只识别常见社会角色词，不猜具体姓名，避免编造。
     */
    private String extractPerson(String text) {
        List<String> hits = new ArrayList<>();
        Matcher m = PERSON_PATTERN.matcher(text);
        while (m.find() && hits.size() < 2) {
            String hit = m.group();
            if (!hits.contains(hit)) hits.add(hit);
        }
        return String.join("、", hits);
    }

    /** 祈使/诉求线索词：命中即认为该片段包含可执行信息；「要(?!是)」用于排除「要是」这种假设连词 */
    private static final Pattern TODO_HINT = Pattern.compile(
            "要(?!是)|需要|先|记得|别忘了|别|不要|注意|去|拿|取|交|排队|缴费|抽血|化验|复诊|挂号|预约|带|吃|喝|坐|换乘|下车|办理|受理|领取|领号");

    /**
     * 抽取时间片段，最多返回两处，用「、」连接。
     *
     * @param text 原文
     * @return 时间描述；未命中返回空串
     */
    private String extractTime(String text) {
        List<String> hits = new ArrayList<>();
        Matcher date = DATE_PATTERN.matcher(text);
        while (date.find() && hits.size() < 2) hits.add(date.group());
        Matcher time = TIME_PATTERN.matcher(text);
        while (time.find() && hits.size() < 2) {
            String hit = time.group();
            // 后一次匹配常常是前一次的子串（如「今天下午四点」之后又匹配到「四点」），
            // 直接丢弃，避免界面上出现重复时间
            boolean duplicate = false;
            for (String h : hits) {
                if (h.equals(hit) || h.contains(hit) || hit.contains(h)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) hits.add(hit);
        }
        return String.join("、", hits);
    }

    /**
     * 抽取地点片段，最多返回两处，去掉「到/去/在/从/往」这类方位介词前缀。
     *
     * @param text 原文
     * @return 地点描述；未命中返回空串
     */
    private String extractPlace(String text) {
        List<String> hits = new ArrayList<>();
        Matcher m = PLACE_PATTERN.matcher(text);
        while (m.find() && hits.size() < 2) {
            String hit = m.group().replaceFirst("^(到|去|在|从|往|找|去往)", "");
            if (!hit.isBlank() && !hits.contains(hit)) hits.add(hit);
        }
        return String.join("、", hits);
    }

    /**
     * 抽取核心诉求：按分句粒度取第一条包含祈使线索词的片段，截断到 30 字符。
     *
     * 用分句而非整句，是因为整句往往把背景、动作、叮嘱揉在一起，
     * 界面上显示「对方要你做什么」比显示「对方说了什么」更有用。
     *
     * @param text 原文
     * @return 诉求描述；未命中返回空串
     */
    private String extractKeyRequest(String text) {
        for (String clause : splitClauses(text)) {
            if (TODO_HINT.matcher(clause).find()) {
                return clause.length() > 30 ? clause.substring(0, 30) + "..." : clause;
            }
        }
        return "";
    }

    /**
     * 抽取待办：按分句粒度保留含祈使线索词的片段，去重后最多三条。
     *
     * @param text 原文
     * @return 待办数组（可能为空）
     */
    private JSONArray extractTodos(String text) {
        JSONArray arr = new JSONArray();
        List<String> seen = new ArrayList<>();
        for (String clause : splitClauses(text)) {
            if (arr.length() >= 3) break;
            if (clause.length() < 2 || !TODO_HINT.matcher(clause).find()) continue;
            if (seen.contains(clause)) continue;
            seen.add(clause);
            arr.put(clause.length() > 25 ? clause.substring(0, 25) + "..." : clause);
        }
        return arr;
    }

    /**
     * 先按句末标点切句，再按逗号/顿号切分句，保留非空项。
     *
     * @param text 原文
     * @return 分句列表
     */
    private List<String> splitClauses(String text) {
        List<String> list = new ArrayList<>();
        if (text == null || text.isBlank()) return list;
        for (String s : text.split("[。！？；\\n\\r]")) {
            for (String clause : s.split("[，,、]")) {
                String t = clause.trim();
                if (!t.isEmpty()) list.add(t);
            }
        }
        return list;
    }

    // ==================== 大模型可用性自检 ====================

    /**
     * 大模型服务健康状态。
     *
     * @param available          当前大模型是否真正可用
     * @param model              当前生效的模型名（候选链中实际可用的那个）
     * @param provider           当前接入的供应商
     * @param reason             不可用时的中文原因（可用时为“正常”）
     * @param errorCode          上游返回的原始错误码，便于排查
     * @param candidates         候选模型链，运维据此知道该开通哪个模型
     * @param circuitRemainingMs 熔断剩余毫秒；0 表示未熔断
     */
    public record HealthStatus(boolean available, String model, String provider,
                               String reason, String errorCode,
                               List<String> candidates, long circuitRemainingMs) {
    }

    /**
     * 「使用声明」里要披露的模型清单。
     *
     * @param provider 供应商展示名，如「百度千帆」
     * @param model    模型标识，如「ernie-5.5-flash-preview」
     * @param primary  是否为该供应商的首选模型（首选失败会自动换下一个）
     */
    public record DisclosureModel(String provider, String model, boolean primary) {
    }

    /**
     * 当前实际配置的模型清单。
     *
     * 为什么要动态给出而不是在界面上写死：
     *   界面上的「使用声明」属于对用户的承诺，写死的模型名一旦后台换了配置
     *   就会变成一句假话——用户以为文字发给了 A 模型，实际发给了 B 模型。
     *   这里从候选链直接取值，声明永远等于事实。
     *
     * 只返回展示名与模型标识，不含任何运行状态（是否可用、错误码、熔断时间），
     * 这些属于运维信息，只在后台管理台可见。
     *
     * @return 供应商与模型清单；没有配置任何供应商时返回空列表
     */
    public List<DisclosureModel> disclosureModels() {
        List<DisclosureModel> list = new ArrayList<>();
        for (Endpoint ep : providerCandidates()) {
            List<String> models = modelsOf(ep);
            for (int i = 0; i < models.size(); i++) {
                list.add(new DisclosureModel(ep.name(), models.get(i), i == 0));
            }
        }
        return list;
    }

    /** 健康状态缓存有效期：5 分钟，避免前端频繁刷新反复打上游接口 */
    private static final long HEALTH_TTL_MS = 5 * 60 * 1000L;
    /** 缓存的健康状态 */
    private volatile HealthStatus cachedHealth;

    /** 上次探测的时间戳 */
    private volatile long healthCheckedAt;

    /**
     * 查询大模型可用性，结果缓存 5 分钟。
     *
     * 设计动机：大模型属于外部依赖，账号未开通模型、额度耗尽、Key 失效
     * 这类问题在应用日志里只是一行 error，界面更是完全静默——用户只会觉得
     * "摘要一直是空的"。这里把状态显式暴露出来，降级从"看不见"变成"看得见"。
     *
     * @param force 是否强制重新探测（忽略缓存）
     * @return 健康状态
     */
    public synchronized HealthStatus checkHealth(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && cachedHealth != null && now - healthCheckedAt < HEALTH_TTL_MS) {
            return cachedHealth;
        }
        HealthStatus status = probe();
        cachedHealth = status;
        healthCheckedAt = now;
        return status;
    }

    /**
     * 实际发起一次最小请求（max_tokens=1），判定上游是否真的可用。
     *
     * @return 健康状态
     */
    private HealthStatus probe() {
        String provider = resolveProviderName(qianfanConfig.getBaseUrl());
        String model = qianfanConfig.getModel();
        if (noProviderConfigured()) {
            return new HealthStatus(false, model, provider, "未配置 API Key，当前返回模拟数据", "NO_KEY",
                    allCandidates(), circuitRemainingMs());
        }
        String[] firstFailure = null;
        // 按「供应商 → 模型」的顺序逐个探测：主供应商欠费时，
        // 另一家供应商（额度账本独立）或同一家的备用模型可能依然可用。
        // 健康状态应当反映「实际能不能用」，而不是「主模型欠没欠费」。
        for (Endpoint ep : providerCandidates()) {
            for (String candidate : modelsOf(ep)) {
                try {
                    JSONObject body = new JSONObject();
                    body.put("model", candidate);
                    body.put("max_tokens", 1);
                    JSONArray messages = new JSONArray();
                    JSONObject userMsg = new JSONObject();
                    userMsg.put("role", "user");
                    userMsg.put("content", "你好");
                    messages.put(userMsg);
                    body.put("messages", messages);

                    String apiUrl = (ep.baseUrl() == null || ep.baseUrl().isBlank())
                            ? DEFAULT_API_URL : ep.baseUrl();
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create(apiUrl))
                            .header("Content-Type", "application/json")
                            .header("Authorization", "Bearer " + ep.apiKey())
                            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                            .timeout(READ_TIMEOUT)
                            .build();
                    HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() == 200) {
                        // 探测成功即视为上游恢复，立刻解除熔断，
                        // 不必等冷却期自然结束
                        closeCircuit();
                        return new HealthStatus(true, candidate, ep.name(), "正常", null,
                                allCandidates(), circuitRemainingMs());
                    }
                    String[] explained = explainHttpFailure(response.statusCode(), response.body());
                    if (firstFailure == null) firstFailure = explained;
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return new HealthStatus(false, candidate, ep.name(), "探测被中断", "INTERRUPTED",
                            allCandidates(), circuitRemainingMs());
                } catch (Exception e) {
                    if (firstFailure == null) {
                        firstFailure = new String[]{"连接失败：" + describeError(e), "CONNECT_FAILED"};
                    }
                }
            }
        }
        if (firstFailure != null) {
            return new HealthStatus(false, model, provider, firstFailure[0], firstFailure[1],
                    allCandidates(), circuitRemainingMs());
        }
        return new HealthStatus(false, model, provider, "连接失败：未找到可用模型", "CONNECT_FAILED",
                allCandidates(), circuitRemainingMs());
    }

    /**
     * 把上游错误翻译成中文原因与错误码。
     *
     * 重点区分 invalid_model 与 invalid_token：前者是"账号下没有可用模型"
     * （控制台未开通或额度失效），后者才是"Key 本身无效"——两者的处置方式完全不同。
     *
     * @param status HTTP 状态码
     * @param body   响应体
     * @return {中文原因, 错误码}
     */
    private String[] explainHttpFailure(int status, String body) {
        String code = String.valueOf(status);
        String message = "";
        try {
            JSONObject json = new JSONObject(body == null ? "" : body);
            JSONObject err = json.optJSONObject("error");
            if (err != null) {
                if (!err.optString("code").isBlank()) code = err.optString("code");
                message = err.optString("message");
            }
        } catch (Exception ignored) {
            // 响应体不是 JSON（如网关返回 HTML），保留 HTTP 状态码即可
        }
        String reason;
        switch (code) {
            case "invalid_model" -> reason = "该账号下没有可用模型（控制台未开通或额度已失效），当前已降级为规则抽取";
            case "account_overdue" -> reason = "账号欠费或额度已耗尽（候选模型均被拒绝），请到千帆控制台充值或开通免费额度，当前已降级为规则抽取";
            case "invalid_token", "invalid_api_key" -> reason = "API Key 无效或已过期，当前已降级为规则抽取";
            case "AccessDenied", "access_denied" -> reason = "无权限访问该模型，当前已降级为规则抽取";
            case "429", "Throttling" -> reason = "调用额度或频率受限，当前已降级为规则抽取";
            case "401" -> reason = "鉴权失败（Key 或模型权限问题），当前已降级为规则抽取";
            case "403" -> reason = "无权访问该接口，当前已降级为规则抽取";
            default -> reason = "大模型服务异常（" + code + "），当前已降级为规则抽取";
        }
        if (!message.isBlank() && !reason.contains(code)) {
            reason = reason + "：" + message;
        }
        return new String[]{reason, code};
    }

    /**
     * 依据 base-url 推断当前接入的供应商，便于前端与日志展示。
     *
     * @return 供应商名称
     */
    private String resolveProvider() {
        return resolveProviderName(qianfanConfig.getBaseUrl());
    }

    /**
     * 从端点地址推断供应商名称（仅用于运维展示，不出现在用户界面）。
     */
    private String resolveProviderName (String rawUrl) {
        String url = rawUrl == null ? "" : rawUrl;
        if (url.contains("qianfan.baidubce.com")) return "百度千帆";
        if (url.contains("api.deepseek.com")) return "DeepSeek";
        if (url.contains("xf-yun.com")) return "讯飞星火";
        if (url.contains("openai")) return "OpenAI 兼容";
        if (url.contains("dashscope")) return "阿里通义千问";
        if (url.contains("bigmodel")) return "智谱GLM";
        if (url.contains("moonshot")) return "月之暗面";
        return url.isBlank() ? "未配置" : "自定义端点";
    }

    // ==================== 模型清单探测 ====================

    /**
     * 单个模型的可用性。
     *
     * @param model    模型名
     * @param usable   是否可正常调用
     * @param latencyMs 实测耗时（毫秒）
     * @param note     说明（失败原因或「可作为推荐」）
     */
    public record ModelProbe(String model, boolean usable, long latencyMs, String note) {
    }

    /**
     * 模型清单探测结果。
     *
     * @param provider   供应商
     * @param listed     账号可见的模型总数
     * @param probes     逐个实测结果
     * @param recommended 建议使用的模型名（纯模型标识，可直接复制进配置；无可建议时为 null）
     * @param accountLevelError 账号级错误码（非空表示所有模型都因账号问题不可用）
     * @param recommendedNote 推荐说明（为什么推荐/为什么尚未实测通过）；无推荐时为 null
     */
    public record ModelInventory(String provider, int listed, List<ModelProbe> probes,
                                  String recommended, String accountLevelError, String recommendedNote) {
        /** 兼容旧的五参构造：说明字段留空 */
        public ModelInventory(String provider, int listed, List<ModelProbe> probes,
                              String recommended, String accountLevelError) {
            this(provider, listed, probes, recommended, accountLevelError, null);
        }
    }

    /**
     * 优先推荐清单：按「是否是主流对话模型」排序，避免推荐到 embedding、OCR、绘图类模型。
     * 顺序即优先级。
     */
    private static final List<String> PREFERRED_MODEL_ORDER = List.of(
            "ernie-5.5-flash-preview", "ernie-5.1", "ernie-5.0",
            "deepseek-v4.1-flash-1017", "deepseek-v4-pro", "deepseek-chat",
            "qwen3.5-27b", "qwen3.5-35b-a3b", "qwen-plus", "qwen-turbo",
            "glm-5.2-fast", "glm-4-flash", "glm-4-plus",
            "ernie-4.5-turbo-32k", "ernie-4.5-turbo-128k", "ernie-speed-128k", "ernie-speed-8k",
            "ernie-3.5-8k", "ernie-4.0-8k", "ernie-4.0-turbo-8k", "ernie-lite-8k", "ernie-tiny-8k");

    /** 明显不是对话模型的关键字，命中则不进入推荐候选 */
    private static final List<String> NON_CHAT_KEYWORDS = List.of(
            "embedding", "bge-", "unlimited-ocr", "unlimited-svg", "image", "ernie-light-dt", "wizshot");

    /**
     * 列出账号可见的模型并逐个实测可用性。
     *
     * 设计动机：账号可用模型与「能成功调用」的模型并不等价——前者来自 /v2/models 清单，
     * 后者受额度、欠费、限流影响。2026-12-07 实测中，配置里的 ernie-4.5-turbo-32k
     * 早已下线（invalid_model），而真实可用的是 ernie-5.5-flash-preview 等新模型。
     * 手工猜模型名既慢又易错，这里把「列清单 + 逐个实测」自动化，直接给出可抄进配置的模型名。
     *
     * @param maxProbe 最多实测多少个模型（控制耗时，上游慢时按此截断）
     * @return 模型清单探测结果
     */
    /** 模型清单探测缓存有效期：60 秒。清单探测会打多次上游，不能让每次点击都穿透 */
    private static final long MODEL_INVENTORY_TTL_MS = 60 * 1000L;

    /** 上次模型清单探测结果 */
    private volatile ModelInventory cachedInventory;

    /** 上次模型清单探测时间 */
    private volatile long inventoryCheckedAt;

    /**
     * 探测账号可用模型清单。
     *
     * 带 60 秒缓存：这是运维诊断接口，不是用户功能，
     * 反复点击不应每次都把整条探测链打一遍上游。
     */
    public ModelInventory inspectModels(int maxProbe) {
        long now = System.currentTimeMillis();
        if (cachedInventory != null && now - inventoryCheckedAt < MODEL_INVENTORY_TTL_MS) {
            return cachedInventory;
        }
        ModelInventory fresh = probeModels(maxProbe);
        cachedInventory = fresh;
        inventoryCheckedAt = now;
        return fresh;
    }

    private ModelInventory probeModels(int maxProbe) {
        String provider = resolveProvider();
        String apiKey = qianfanConfig.getApiKey();
        if (apiKey == null || apiKey.isBlank() || isPlaceholderKey()) {
            return new ModelInventory(provider, 0, List.of(), null, "NO_KEY",
                    "未配置 API Key，无法探测模型清单");
        }
        ModelListResult listResult = listModels(apiKey);
        List<String> listed = listResult.models();
        if (listed.isEmpty()) {
            // 清单拉取失败要给出可诊断的原因，而不是笼统地说"没有模型"——
            // 否则使用者会误以为账号下真的一个模型都没有，白白去控制台开通。
            String code = listResult.errorCode() == null ? "NO_MODEL_LIST" : listResult.errorCode();
            return new ModelInventory(provider, 0, List.of(), null, code, listResult.detail());
        }

        // 只对「对话类候选」做实测，避免把 embedding/OCR 模型也拉去聊天
        List<String> candidates = listed.stream()
                .filter(m -> NON_CHAT_KEYWORDS.stream().noneMatch(k -> m.toLowerCase().contains(k)))
                .limit(Math.max(1, maxProbe))
                .toList();

        List<ModelProbe> probes = new ArrayList<>();
        String accountLevelError = null;
        for (String m : candidates) {
            long t0 = System.currentTimeMillis();
            String[] outcome = probeOne(m, apiKey);
            long cost = System.currentTimeMillis() - t0;
            boolean usable = "OK".equals(outcome[0]);
            probes.add(new ModelProbe(m, usable, cost, outcome[1]));
            if (!usable && isAccountLevelCode(outcome[0])) {
                // 账号级错误对所有模型一致，一旦出现即可判定，无需继续试
                accountLevelError = outcome[0];
                break;
            }
        }

        String recommended = pickRecommended(probes, listed);
        return new ModelInventory(provider, listed.size(), probes, recommended, accountLevelError,
                buildRecommendedNote(recommended, accountLevelError, probes));
    }

    /**
     * 生成推荐说明文字。与模型名分开承载，避免污染可直接复制的模型标识。
     *
     * @param recommended       推荐模型名（可能为 null）
     * @param accountLevelError 账号级错误码（可能为 null）
     * @param probes            实测结果
     * @return 说明文字；无需说明时返回 null
     */
    private String buildRecommendedNote(String recommended, String accountLevelError,
                                        List<ModelProbe> probes) {
        if (recommended == null) return null;
        boolean verified = probes.stream()
                .anyMatch(p -> p.usable() && p.model().equals(recommended));
        if (verified) {
            return "已实测可正常调用，可直接填入 application.yml 的 model 字段";
        }
        if (accountLevelError != null) {
            return "该模型在账号可见清单中，但因账号状态问题（" + accountLevelError
                    + "）未能实测通过；恢复额度后无需改代码即可自动生效";
        }
        return "该模型在账号可见清单中，但本轮探测未覆盖到，建议恢复额度后实测确认";
    }

    /**
     * 上游错误码是否属于「账号级」问题——这类错误对所有模型一致，继续试没有意义。
     *
     * @param code 错误码
     * @return 是否账号级
     */
    private boolean isAccountLevelCode(String code) {
        return "account_overdue".equals(code)
                || "invalid_token".equals(code)
                || "invalid_api_key".equals(code)
                || "Unauthorized".equals(code)
                || "401".equals(code)
                || "403".equals(code);
    }

    /**
     * 探测单个模型能否完成一次最小对话。
     *
     * @param model  模型名
     * @param apiKey 密钥
     * @return {状态码或OK, 说明}
     */
    private String[] probeOne(String model, String apiKey) {
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("max_tokens", 8);
            JSONArray messages = new JSONArray();
            JSONObject userMsg = new JSONObject();
            userMsg.put("role", "user");
            userMsg.put("content", "你好");
            messages.put(userMsg);
            body.put("messages", messages);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(chatEndpoint()))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .timeout(READ_TIMEOUT)
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                try {
                    JSONObject resp = new JSONObject(response.body());
                    JSONArray choices = resp.optJSONArray("choices");
                    JSONObject msg = choices == null ? null : choices.optJSONObject(0).optJSONObject("message");
                    String content = msg == null ? "" : msg.optString("content", "");
                    if (content.isBlank()) return new String[]{"EMPTY_CONTENT", "返回内容为空"};
                    return new String[]{"OK", "可正常调用"};
                } catch (Exception e) {
                    return new String[]{"BAD_RESPONSE", "响应格式异常"};
                }
            }
            String[] explained = explainHttpFailure(response.statusCode(), response.body());
            return new String[]{explained[1], explained[0]};
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return new String[]{"INTERRUPTED", "探测被中断"};
        } catch (Exception e) {
            return new String[]{"CONNECT_FAILED", "连接失败：" + describeError(e)};
        }
    }

    /**
     * 从实测结果中挑选推荐模型：优先取优先清单中排在前面的可用模型，
     * 清单外的可用模型按响应速度兜底。
     *
     * <p>返回的必须是<b>纯模型名</b>——这个接口的价值就在于让人把结果直接复制进
     * application.yml 的 model 字段。一旦在名字里混入「（待额度恢复后验证）」这类
     * 说明文字，复制过去就成了一个上游根本不认识的模型名，反而制造新问题。
     * 说明文字统一放在 recommendedNote 字段里，由调用方决定要不要展示。</p>
     *
     * @param probes 实测结果
     * @param listed 账号可见的模型清单
     * @return 推荐模型名（纯模型标识）；确实没有可建议项时返回 null
     */
    private String pickRecommended(List<ModelProbe> probes, List<String> listed) {
        for (String preferred : PREFERRED_MODEL_ORDER) {
            for (ModelProbe p : probes) {
                if (p.usable() && p.model().equals(preferred)) return preferred;
            }
        }
        // 优先清单未命中：在可用模型里挑响应最快且已实测的
        ModelProbe best = null;
        for (ModelProbe p : probes) {
            if (!p.usable()) continue;
            if (best == null || p.latencyMs() < best.latencyMs()) best = p;
        }
        if (best != null) return best.model();
        // 一个都没测成功，但优先清单里的模型在账号可见清单中 → 给出首选作为建议
        for (String preferred : PREFERRED_MODEL_ORDER) {
            if (listed.contains(preferred)) return preferred;
        }
        return null;
    }

    /**
     * 模型清单拉取结果。区分「拉到了但为空」与「拉取本身失败」——
     * 这两种情况对应的处置方式完全不同，不能混为一谈。
     *
     * @param models    模型名列表
     * @param errorCode 失败码；成功时为 null
     * @param detail    失败详情；成功时为 null
     */
    private record ModelListResult(List<String> models, String errorCode, String detail) {
        static ModelListResult ok(List<String> models) {
            return new ModelListResult(models, null, null);
        }

        static ModelListResult fail(String errorCode, String detail) {
            return new ModelListResult(List.of(), errorCode, detail);
        }
    }

    /**
     * 调用模型清单接口。千帆的清单路径与对话路径不同，需从 base-url 推导。
     *
     * <p>失败时必须保留原因（状态码 / 响应体片段 / 异常信息）。上游清单接口偶发失败时，
     * 若把异常吞掉只返回空列表，外部只能看到"账号下没有模型"，会误导使用者去控制台
     * 反复开通模型，而真实原因可能只是一次网络抖动。</p>
     *
     * @param apiKey 密钥
     * @return 清单拉取结果（成功时 models 非空，失败时带 errorCode 与 detail）
     */
    private ModelListResult listModels(String apiKey) {
        List<String> result = new ArrayList<>();
        String endpoint = modelsEndpoint();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("Authorization", "Bearer " + apiKey)
                    .timeout(READ_TIMEOUT)
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                String detail = "模型清单接口返回 HTTP " + response.statusCode()
                        + "：" + summarizeBody(response.body());
                log.warn("模型清单接口调用失败：{}", detail);
                return ModelListResult.fail("MODEL_LIST_HTTP_" + response.statusCode(), detail);
            }
            JSONObject json = new JSONObject(response.body());
            JSONArray data = json.optJSONArray("data");
            if (data == null) {
                String detail = "模型清单接口响应中没有 data 数组：" + summarizeBody(response.body());
                log.warn("模型清单接口响应格式异常：{}", detail);
                return ModelListResult.fail("MODEL_LIST_BAD_FORMAT", detail);
            }
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id");
                if (!id.isBlank()) result.add(id);
            }
            if (result.isEmpty()) {
                String detail = "模型清单接口返回成功，但 data 数组内没有模型标识";
                log.warn("模型清单为空：{}", detail);
                return ModelListResult.fail("NO_MODEL_LIST", detail);
            }
            return ModelListResult.ok(result);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return ModelListResult.fail("MODEL_LIST_INTERRUPTED", "模型清单探测被中断");
        } catch (HttpTimeoutException te) {
            String detail = "模型清单接口超时（" + READ_TIMEOUT.toSeconds() + " 秒）";
            log.warn("模型清单接口超时：{}", detail);
            return ModelListResult.fail("MODEL_LIST_TIMEOUT", detail);
        } catch (Exception e) {
            String detail = "模型清单接口连接失败：" + describeError(e);
            log.warn("模型清单接口调用异常：{}", detail);
            return ModelListResult.fail("MODEL_LIST_CONNECT_FAILED", detail);
        }
    }

    /**
     * 截取响应体片段用于诊断信息，避免把超长响应整段写进日志。
     *
     * @param body 响应体
     * @return 最多 200 字的片段
     */
    private String summarizeBody(String body) {
        if (body == null || body.isBlank()) return "(空响应体)";
        String trimmed = body.trim();
        return trimmed.length() <= 200 ? trimmed : trimmed.substring(0, 200) + "…";
    }

    /**
     * 推导模型清单接口地址。
     *
     * @return 清单接口 URL
     */
    private String modelsEndpoint() {
        String base = qianfanConfig.getBaseUrl() == null ? "" : qianfanConfig.getBaseUrl().trim();
        if (base.contains("/chat/completions")) {
            return base.replace("/chat/completions", "/models");
        }
        if (base.isBlank()) return DEFAULT_API_URL.replace("/chat/completions", "/models");
        return base.endsWith("/") ? base + "models" : base + "/models";
    }

    /**
     * 推导对话接口地址。
     *
     * @return 对话接口 URL
     */
    private String chatEndpoint() {
        String base = qianfanConfig.getBaseUrl() == null ? "" : qianfanConfig.getBaseUrl().trim();
        return base.isBlank() ? DEFAULT_API_URL : base;
    }

    // ==================== 沟通教练 ====================
    //
    // 产品定位：市面上的听障沟通工具基本止步于「把声音变成字」，输出即终点。
    // 教练能力多走一步——基于整段对话反过来告诉用户
    // 「你该追问什么、哪些关键事项还没落实、哪些数字可能听岔了」，
    // 把工具从转写器变成一个闭环。这是我方区别于同类产品的核心能力，
    // 因此降级时宁可少给也绝不能编造事实。

    /** 金额表达：128元、3万5、120块、¥99 */
    private static final Pattern MONEY_PATTERN = Pattern.compile(
            "[¥￥]?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:万元|元钱|块钱|元|块|万)");

    /** 电话与证件号：11 位手机、座机、18 位身份证 */
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "1[3-9]\\d{9}|0\\d{2,3}-?\\d{7,8}|\\d{17}[0-9Xx]");

    /**
     * 沟通教练：根据一次沟通的完整记录，给出追问建议、待落实事项、
     * 改进策略与需二次核对的信息。
     *
     * @param joinedTranscript 多轮对话拼接文本
     * @param scene            当前场景（可为 null）
     * @return 合法 JSON 字符串，字段 clarify / missed / strategy / risk
     */
    public String coach(String joinedTranscript, String scene) {
        if (joinedTranscript == null || joinedTranscript.isBlank()) {
            log.info("沟通教练输入为空，跳过上游调用");
            return emptyCoachResult();
        }
        String prompt = "你是一位帮助听障人士完成面对面沟通的助手。"
                + "下面是一次沟通的多轮记录。听障用户最大的风险是「没听清关键数字」和「不知道该追问什么」。"
                + "请基于记录内容，以JSON格式返回，必须包含以下字段："
                + "clarify(建议用户追问的问题数组，2-4条，每条都是一句能直接说出口的完整问句), "
                + "missed(对方提到但用户尚未落实或确认的关键事项数组，0-4条，每条20字以内), "
                + "strategy(下次同类沟通的改进建议数组，1-3条，每条25字以内), "
                + "risk(需要二次核对的敏感信息数组，0-4条，每条必须包含记录中出现过的具体数字或名称)。"
                + (scene != null && !scene.isBlank() ? "当前沟通场景是：" + scene + "。" : "")
                + "所有内容必须基于记录中真实出现的信息，不要编造。只返回纯JSON，不要包含markdown代码块标记。";
        String content;
        try {
            content = callWithCandidateFallback(joinedTranscript, prompt);
            JSONObject parsed = parseJsonSafely(content);
            if (parsed != null) return normalizeCoach(parsed).toString();
            log.warn("沟通教练返回内容不是合法 JSON，改用规则抽取");
        } catch (Exception e) {
            log.warn("沟通教练调用失败，返回降级结果: {}", describeError(e));
        }
        return buildDegradedCoach(joinedTranscript, scene);
    }

    /**
     * 表达预测（F1 的 L3 层）：根据用户已输入的文字、场景与上文，
     * 生成 3-4 条「用户接下来可能要说」的完整口语句子。
     *
     * 失败、未配置模型或熔断冷却中一律返回空列表：
     * 调用方一定还有本地句式兜底，输入框绝不能因为模型不可用而卡住。
     *
     * @param input   用户已在输入框打出的文字（至少 2 个字）
     * @param scene   场景标签（可为空）
     * @param context 上文要点（可为空）
     * @return 候选句列表，永不返回 null
     */
    public List<String> suggest(String input, String scene, String context) {
        List<String> result = new ArrayList<>();
        if (input == null || input.trim().length() < 2) return result;
        if (noProviderConfigured() || isUpstreamBlocked()) {
            log.info("表达预测跳过上游调用（未配置或熔断中）");
            return result;
        }
        String prompt = "你是帮助听障人士开口说话的助手。用户正在面对面沟通，已经打出了：「"
                + clip(input.trim(), 60) + "」。"
                + (scene != null && !scene.isBlank() ? "沟通场景是：" + scene + "。" : "")
                + (context != null && !context.isBlank() ? "上文要点：" + clip(context, 200) + "。" : "")
                + "请给出 3 到 4 条用户接下来最可能要说出口的话。要求：每条都是完整、礼貌、第一人称的口语句子；"
                + "不超过 40 个字；必须承接用户已输入的意思；不要复述用户原话；不要编造事实。"
                + "只返回纯JSON：{\"candidates\":[\"句子1\",\"句子2\"]}，不要包含markdown代码块标记。";
        try {
            JSONObject parsed = parseJsonSafely(callWithCandidateFallback(input, prompt));
            if (parsed != null) {
                JSONArray arr = parsed.optJSONArray("candidates");
                if (arr != null) {
                    for (int i = 0; i < arr.length() && result.size() < 4; i++) {
                        String v = arr.optString(i, "").trim();
                        if (v.isEmpty() || v.length() > 60) continue;
                        if (!result.contains(v)) result.add(v);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("表达预测调用失败，交由本地候选兜底: {}", describeError(e));
        }
        return result;
    }

    /**
     * 电话沟通护航（循证调研 P0-2：接打电话以 58% 列听障用户最难独立完成事项首位）。
     *
     * 浏览器拿不到蜂窝通话音频，因此只覆盖 Web 可实现的两个环节：
     *   stage=prep    拨打前：开场说明、IVR 菜单预判、必问问题、必记字段、文字渠道请求语；
     *   stage=extract 挂机后：从粘贴的笔记/短信中抽取编号、金额、时限、待办与跟进文本。
     * 模型不可用时 prep 走分场景静态模板，extract 走正则实体抽取，结果均带 _degraded，
     * 前端必须让用户知道当前是规则降级结果。
     *
     * @param stage   prep / extract
     * @param input   prep 时为通话目标；extract 时为通话笔记原文
     * @param context prep 时的补充背景（单号/对方身份等），extract 不用
     * @return 合法 JSON 字符串（永不抛给调用方）
     */
    public String callEscort(String stage, String input, String context) {
        boolean prep = !"extract".equalsIgnoreCase(stage);
        String safeInput = clip(input == null ? "" : input.trim(), prep ? 800 : 4000);
        String safeContext = clip(context == null ? "" : context.trim(), 600);
        if (safeInput.isEmpty()) {
            return prep ? escortPrepFallback().toString() : escortExtractFallback("").toString();
        }
        String prompt = prep ? escortPrepPrompt(safeInput, safeContext) : escortExtractPrompt(safeInput);
        try {
            JSONObject parsed = parseJsonSafely(callWithCandidateFallback(safeInput, prompt));
            if (parsed != null) {
                return prep ? normalizeEscortPrep(parsed).toString() : normalizeEscortExtract(parsed).toString();
            }
            log.warn("电话护航返回内容不是合法 JSON，改用规则降级");
        } catch (Exception e) {
            log.warn("电话护航调用失败，返回降级结果: {}", describeError(e));
        }
        return prep ? escortPrepFallback().toString() : escortExtractFallback(safeInput).toString();
    }

    private String escortPrepPrompt(String goal, String context) {
        return "你是帮助听障人士准备电话沟通的助手。用户要拨打或接听一通重要电话，通话目标是：「" + goal + "」。"
                + (context.isEmpty() ? "" : "补充背景：「" + context + "」。")
                + "浏览器无法采集蜂窝通话音频，你只做拨打前准备。请基于生活常识与用户目标预测这通电话的流程，"
                + "严格只返回纯 JSON（不要 markdown 代码块），字段如下："
                + "opening: 一句 20-50 字第一人称开场，主动说明自己是听障人士、电话里听不清、请对方放慢语速并把重要信息用短信或文字发送；"
                + "menuPredictions: 对方语音菜单或前台典型引导的 3-5 条短句数组（例如「普通话服务请按 1」「请提供订单号」），每条不超过 30 字；"
                + "questions: 用户必须问清的 4-6 个问题数组，每条都是可直接照读的完整问句，覆盖关键编号、办理时限、费用与下一步凭证；"
                + "recordFields: 通话中必须逐字记录的 4-8 个字段名数组（例如 客服工号、办理截止时间）；"
                + "textRequest: 一句不超过 60 字、可直接发送给客服或联系人的文字，请求改用短信或 App 文字沟通；"
                + "tips: 2-3 条拨打策略数组（例如开免提并用另一台设备实时转写、准备纸笔逐字记录编号），每条不超过 40 字。"
                + "不要编造用户未提供的具体单号、金额、日期；需要这些值时用「我的单号」这类占位说法。";
    }

    private String escortExtractPrompt(String notes) {
        return "你是帮助听障人士整理电话沟通结果的助手。下面是用户在通话后粘贴的笔记、短信或转写片段，"
                + "可能有错别字、口语化和顺序混乱：\n\"\"\"\n" + notes + "\n\"\"\"\n"
                + "请只依据文本中真实出现的信息整理，严格只返回纯 JSON（不要 markdown 代码块），字段如下："
                + "org: 对方机构或公司名称，没有则空字符串；"
                + "ticketNo: 工号/单号/订单号/案件编号，没有则空字符串；"
                + "amount: 涉及金额，保留原文数字与货币单位，没有则空字符串；"
                + "deadline: 对方给出的时限或日期，没有则空字符串；"
                + "contact: 回拨号码或其他联系方式，没有则空字符串；"
                + "keyFacts: 3-6 条关键事实数组，每条不超过 50 字，必须来自原文；"
                + "todos: 用户接下来要办的事的数组，1-6 条，每条不超过 50 字，动作明确并保留原文中的时限与编号；"
                + "followUpText: 一段 100-200 字、可直接发送的跟进/确认/投诉文字，第一人称，包含已确认的编号、时限与诉求；"
                + "信息不足的位置用【】提示用户补全，绝不允许虚构编号、金额或承诺。";
    }

    private JSONObject normalizeEscortPrep(JSONObject p) {
        JSONObject o = new JSONObject();
        String opening = clip(p.optString("opening", "").trim(), 120);
        o.put("opening", opening.isEmpty() ? ESCORT_DEFAULT_OPENING : opening);
        o.put("menuPredictions", normalizeStringArray(p.optJSONArray("menuPredictions"), 5, 40));
        o.put("questions", normalizeStringArray(p.optJSONArray("questions"), 6, 100));
        o.put("recordFields", normalizeStringArray(p.optJSONArray("recordFields"), 8, 20));
        String textRequest = clip(p.optString("textRequest", "").trim(), 120);
        o.put("textRequest", textRequest.isEmpty() ? ESCORT_DEFAULT_TEXT_REQUEST : textRequest);
        o.put("tips", normalizeStringArray(p.optJSONArray("tips"), 3, 60));
        o.put("_degraded", false);
        return o;
    }

    private JSONObject normalizeEscortExtract(JSONObject p) {
        JSONObject o = new JSONObject();
        o.put("org", clip(p.optString("org", "").trim(), 60));
        o.put("ticketNo", clip(p.optString("ticketNo", "").trim(), 60));
        o.put("amount", clip(p.optString("amount", "").trim(), 40));
        o.put("deadline", clip(p.optString("deadline", "").trim(), 60));
        o.put("contact", clip(p.optString("contact", "").trim(), 40));
        o.put("keyFacts", normalizeStringArray(p.optJSONArray("keyFacts"), 6, 60));
        o.put("todos", normalizeStringArray(p.optJSONArray("todos"), 6, 80));
        o.put("followUpText", clip(p.optString("followUpText", "").trim(), 500));
        o.put("_degraded", false);
        return o;
    }

    private static final String ESCORT_DEFAULT_OPENING =
            "您好，我是听障人士，电话里听不太清，麻烦您语速慢一点，重要的编号、金额和时间请用短信发给我，谢谢。";
    private static final String ESCORT_DEFAULT_TEXT_REQUEST =
            "我是听障人士，电话沟通有困难，麻烦将重要信息通过短信或 App 文字消息发给我，感谢理解。";

    /**
     * 课堂学习护航模块（电话护航降级模板见本类后部 escortPrepFallback）。
     * 课堂转写会被结构化为大纲、知识点、作业卡、复习卡与提问话术；模型不可用时走规则抽取降级。
     */
    /**
     * 课堂学习护航（听障学生学习增效 MVP）：把课堂/讲座/网课转写或粘贴笔记，
     * 结构化成可复习的学习资产。
     *
     * 输出契约（前端 StudyPanel.vue 按此渲染）：
     * title/summary/outline/keyPoints/assignments[{task,due}]/questions/
     * reviewCards[{q,a}]/askTeacher，以及 _degraded 标记。
     * 模型不可用或返回非法 JSON 时走规则抽取降级，用户至少能拿到按原文整理的要点。
     *
     * @param text  课堂转写/笔记原文（调用方已限长）
     * @param title 用户选填的课程标题（可为空）
     * @return 合法 JSON 字符串（永不抛给调用方）
     */
    public String studyNotes(String text, String title) {
        String safeText = clip(text == null ? "" : text.trim(), 12000);
        String safeTitle = clip(title == null ? "" : title.trim(), 80);
        if (safeText.length() < 20) {
            return studyNotesFallback(safeText, safeTitle).toString();
        }
        try {
            JSONObject parsed = parseJsonSafely(callPrimaryOnce(safeText, studyNotesPrompt(safeText, safeTitle), STUDY_NOTES_TIMEOUT));
            if (parsed != null) {
                return normalizeStudyNotes(parsed, safeTitle).toString();
            }
            log.warn("课堂学习笔记返回内容不是合法 JSON，改用规则降级");
        } catch (Exception e) {
            log.warn("课堂学习笔记调用失败，返回降级结果: {}", describeError(e));
        }
        return studyNotesFallback(safeText, safeTitle).toString();
    }

    private String studyNotesPrompt(String notes, String title) {
        return "你是专门帮助听障学生的课堂学习助理。听障学生听课要同时看字幕、辨认口型和记录，"
                + "比普通学生更容易遗漏连贯讲解。下面是这节课的实时转写或课后粘贴笔记（可能含错别字、口语重复、无标点）：\n"
                + (title.isEmpty() ? "" : "课程标题：「" + title + "」\n")
                + "\"\"\"\n" + notes + "\n\"\"\"\n"
                + "请只依据上面文本中真实出现的内容整理，绝不允许虚构教师没讲过的知识点、作业或日期。"
                + "严格只返回纯 JSON（不要 markdown 代码块），字段如下："
                + "title: 不超过 30 字的课题；若给了课程标题就优先使用；"
                + "summary: 80-160 字本节课内容概述，用学生能直接复习的书面语；"
                + "outline: 课堂脉络数组，4-8 条，每条不超过 60 字，按讲授顺序；"
                + "keyPoints: 核心知识点数组，4-8 条，每条不超过 160 字，保留关键术语、公式、结论；"
                + "assignments: 作业/考试/提交事项数组，每项是对象 {\"task\":\"具体任务\",\"due\":\"原文中的时间要求，没有则空字符串\"}，"
                + "只收录文本明确布置的事项，没有就返回空数组；"
                + "questions: 学生课后仍应弄清的问题数组，3-5 条，每条不超过 120 字，必须来自文本中讲得不清或可能没讲透的点；"
                + "reviewCards: 复习自测卡数组，4-6 张，每张是 {\"q\":\"问题或名词解释题\",\"a\":\"依据课堂内容给出的答案\"}，"
                + "答案不超过 200 字且必须来自原文；"
                + "askTeacher: 2-4 条可直接发给老师或同学的礼貌提问句，第一人称、不超过 120 字，"
                + "用于请求课件、文字稿、放慢语速或确认作业要求。";
    }

    private JSONObject normalizeStudyNotes(JSONObject p, String fallbackTitle) {
        JSONObject o = new JSONObject();
        String title = clip(p.optString("title", "").trim(), 80);
        o.put("title", title.isEmpty() ? (fallbackTitle.isEmpty() ? "课堂学习笔记" : fallbackTitle) : title);
        o.put("summary", clip(p.optString("summary", "").trim(), 400));
        o.put("outline", normalizeStringArray(p.optJSONArray("outline"), 8, 80));
        o.put("keyPoints", normalizeStringArray(p.optJSONArray("keyPoints"), 8, 200));

        JSONArray assignments = new JSONArray();
        JSONArray rawAssignments = p.optJSONArray("assignments");
        if (rawAssignments != null) {
            for (int i = 0; i < rawAssignments.length() && assignments.length() < 6; i++) {
                JSONObject a = rawAssignments.optJSONObject(i);
                if (a == null) continue;
                String task = clip(a.optString("task", "").trim(), 160);
                if (task.isEmpty()) continue;
                JSONObject item = new JSONObject();
                item.put("task", task);
                item.put("due", clip(a.optString("due", "").trim(), 60));
                assignments.put(item);
            }
        }
        o.put("assignments", assignments);

        o.put("questions", normalizeStringArray(p.optJSONArray("questions"), 5, 160));

        JSONArray cards = new JSONArray();
        JSONArray rawCards = p.optJSONArray("reviewCards");
        if (rawCards != null) {
            for (int i = 0; i < rawCards.length() && cards.length() < 6; i++) {
                JSONObject c = rawCards.optJSONObject(i);
                if (c == null) continue;
                String q = clip(c.optString("q", "").trim(), 120);
                String a = clip(c.optString("a", "").trim(), 300);
                if (q.isEmpty() || a.isEmpty()) continue;
                JSONObject card = new JSONObject();
                card.put("q", q);
                card.put("a", a);
                cards.put(card);
            }
        }
        o.put("reviewCards", cards);
        o.put("askTeacher", normalizeStringArray(p.optJSONArray("askTeacher"), 4, 160));
        o.put("_degraded", false);
        return o;
    }

    /** 模型不可用时的规则降级：切句 → 关键词抽要点/作业 → 生成最低可用复习卡与提问句。 */
    private JSONObject studyNotesFallback(String text, String title) {
        JSONObject o = new JSONObject();
        o.put("title", title.isEmpty() ? "课堂学习笔记（规则整理）" : title);

        List<String> sentences = splitStudySentences(text);
        String[] pointMarkers = {"定义", "概念", "重点", "核心", "原理", "定理", "公式", "方法", "结论",
                "因为", "所以", "首先", "其次", "最后", "关键", "需要掌握", "指的是", "特点", "作用"};
        String[] todoMarkers = {"作业", "提交", "截止", "deadline", "下周", "明天", "周五", "周一",
                "考试", "复习", "预习", "报告", "论文", "交"};

        List<String> points = new ArrayList<>();
        JSONArray assignments = new JSONArray();
        for (String s : sentences) {
            if (points.size() < 8 && containsAny(s, pointMarkers)) points.add(s);
            if (assignments.length() < 5 && containsAny(s, todoMarkers)) {
                JSONObject item = new JSONObject();
                item.put("task", s.length() > 160 ? s.substring(0, 160) : s);
                item.put("due", "");
                assignments.put(item);
            }
        }
        // 关键词没命中时退化为较长的前几句，保证笔记不是空壳
        if (points.isEmpty()) {
            for (String s : sentences) {
                if (points.size() >= 6) break;
                if (s.length() >= 12) points.add(s);
            }
        }

        JSONArray outline = new JSONArray();
        for (int i = 0; i < sentences.size() && outline.length() < 6; i++) {
            String s = sentences.get(i);
            outline.put(s.length() > 60 ? s.substring(0, 60) : s);
        }
        JSONArray keyPoints = new JSONArray();
        JSONArray cards = new JSONArray();
        for (int i = 0; i < points.size(); i++) {
            String p = points.get(i);
            keyPoints.put(p.length() > 200 ? p.substring(0, 200) : p);
            if (cards.length() < 4) {
                JSONObject card = new JSONObject();
                card.put("q", "复习要点 " + (cards.length() + 1) + "：请复述下面的内容");
                card.put("a", p.length() > 300 ? p.substring(0, 300) : p);
                cards.put(card);
            }
        }
        JSONArray questions = new JSONArray()
                .put("这节课的重点我想再确认一下，老师能否提示最需要优先复习的部分？")
                .put("刚才有一处我没跟上，能否推荐对应的课件章节或参考资料？")
                .put("请问课后作业的具体要求和提交截止时间是什么？");
        JSONArray askTeacher = new JSONArray()
                .put("老师您好，我是听障学生，课堂上有些内容没来得及看全字幕，能否把本节课的课件或文字稿分享给我？")
                .put("这节课我有几个知识点没完全理解，方便课后向您请教吗？")
                .put("请问作业的提交格式和截止时间能否用文字再发我一份？谢谢老师。");

        o.put("summary", points.isEmpty()
                ? "（智能概述暂不可用，以下为从原文按顺序提取的句子，请结合课件核对。）"
                : clip(String.join(" ", points.subList(0, Math.min(2, points.size()))), 400));
        o.put("outline", outline);
        o.put("keyPoints", keyPoints);
        o.put("assignments", assignments);
        o.put("questions", questions);
        o.put("reviewCards", cards);
        o.put("askTeacher", askTeacher);
        o.put("_degraded", true);
        o.put("_degradedReason", "智能整理服务暂不可用，当前为按原文句子规则提取的结果");
        return o;
    }

    private List<String> splitStudySentences(String text) {
        List<String> list = new ArrayList<>();
        if (text == null || text.isBlank()) return list;
        // 先按换行/句末标点切，再清理转写常见的重复语气与多余空白
        String[] parts = text.split("[\\r\\n。！？!?；;]+");
        for (String raw : parts) {
            String s = raw.replaceAll("[ \\t]+", " ").trim();
            if (s.length() < 6) continue;
            if (s.length() > 220) s = s.substring(0, 220);
            if (!list.contains(s)) list.add(s);
            if (list.size() >= 60) break;
        }
        return list;
    }

    private boolean containsAny(String s, String[] markers) {
        for (String m : markers) {
            if (s.contains(m)) return true;
        }
        return false;
    }

    // ==================== F7-2 本课内容追问（带可核验原文引用） ====================

    /**
     * 课堂学习护航二期：学生就当前课堂原文自由提问。
     * 与普通聊天问答的区别：答案必须只依据传入的课堂转写，且 quotes 要逐字命中原文，
     * 防止模型编造老师没讲过的内容；模型不可用时退化为基于二元词重合的原句检索。
     *
     * @return 契约 {"answer":"","quotes":[""],"_degraded":false} 的合法 JSON 字符串
     */
    public String studyAsk(String text, String question) {
        String safeText = clip(text == null ? "" : text.trim(), 12000);
        String safeQuestion = clip(question == null ? "" : question.trim(), 200);
        if (safeText.length() < 20 || safeQuestion.length() < 2) {
            return studyAskFallback(safeText, safeQuestion).toString();
        }
        try {
            JSONObject parsed = parseJsonSafely(
                    callPrimaryOnce(safeQuestion, studyAskPrompt(safeText, safeQuestion), STUDY_ASK_TIMEOUT));
            if (parsed != null) {
                return normalizeStudyAsk(parsed, safeText, safeQuestion).toString();
            }
            log.warn("本课问答返回内容不是合法 JSON，改用规则检索降级");
        } catch (Exception e) {
            log.warn("本课问答调用失败，返回降级结果: {}", describeError(e));
        }
        return studyAskFallback(safeText, safeQuestion).toString();
    }

    private String studyAskPrompt(String notes, String question) {
        return "你是专门帮助听障学生的课堂答疑助教。下面是本节课的实时转写或笔记（可能含错别字、口语重复），"
                + "以及听障学生的课后提问。\n"
                + "课堂原文：\n\"\"\"\n" + notes + "\n\"\"\"\n"
                + "学生提问：" + question + "\n"
                + "回答规则：1. 只能依据上面原文真实出现的内容回答，绝不允许虚构原文没有的知识点、数字或作业要求；"
                + "原文没有依据时，answer 直接说明「这段课堂转写里没有提到……」并建议换个问法或向老师确认；"
                + "2. answer 用简短清楚的书面语，不超过 220 字，适合听障学生课后复习；"
                + "3. quotes 放 1-3 条与答案最相关的原文句子，必须从原文逐字摘录（允许截取，不得改写、不得拼接不同句子）；"
                + "4. 严格只返回纯 JSON（不要 markdown 代码块）：{\"answer\":\"\",\"quotes\":[\"\"]}";
    }

    private JSONObject normalizeStudyAsk(JSONObject p, String text, String question) {
        String answer = clip(p.optString("answer", "").trim(), 600);
        if (answer.isEmpty()) {
            return studyAskFallback(text, question);
        }
        JSONArray quotes = new JSONArray();
        String normSource = normalizeForGround(text);
        JSONArray rawQuotes = p.optJSONArray("quotes");
        if (rawQuotes != null) {
            for (int i = 0; i < rawQuotes.length() && quotes.length() < 3; i++) {
                String q = clip(rawQuotes.optString(i, "").trim(), 220);
                String nq = normalizeForGround(q);
                // 引用必须能在原文中逐字（忽略标点/空白/大小写差异）核验，否则丢弃防编造
                if (q.length() >= 6 && nq.length() >= 4 && normSource.contains(nq)) {
                    quotes.put(q);
                }
            }
        }
        JSONObject o = new JSONObject();
        o.put("answer", answer);
        boolean degraded = false;
        if (quotes.length() == 0) {
            // 模型给了答案但没给可核验引用：用规则检索补原句，并明确标注部分降级
            JSONObject fb = studyAskFallback(text, question);
            JSONArray fbQuotes = fb.optJSONArray("quotes");
            if (fbQuotes != null) {
                for (int i = 0; i < fbQuotes.length() && quotes.length() < 3; i++) {
                    quotes.put(fbQuotes.optString(i));
                }
            }
            degraded = true;
            o.put("_degradedReason", "智能回答未提供可核对的原文引用，已补充原文检索句子");
        }
        o.put("quotes", quotes);
        o.put("_degraded", degraded);
        return o;
    }

    /** 规则降级：问题二元词/英文数字词与原文句子做重合打分，取最相关 3 句并按原文顺序排列。 */
    private JSONObject studyAskFallback(String text, String question) {
        JSONObject o = new JSONObject();
        List<String> sentences = splitStudySentences(text);
        List<String> terms = studyQueryTerms(question);

        String[] ranked = new String[3];
        int[] scores = new int[3];
        for (String s : sentences) {
            int score = 0;
            for (String t : terms) {
                if (s.contains(t)) score += t.length() >= 2 ? 2 : 1;
            }
            if (score <= 0) continue;
            if (score > scores[0]) {
                scores[2] = scores[1]; ranked[2] = ranked[1];
                scores[1] = scores[0]; ranked[1] = ranked[0];
                scores[0] = score; ranked[0] = s;
            } else if (score > scores[1]) {
                scores[2] = scores[1]; ranked[2] = ranked[1];
                scores[1] = score; ranked[1] = s;
            } else if (score > scores[2]) {
                scores[2] = score; ranked[2] = s;
            }
        }
        List<String> picked = new ArrayList<>();
        for (String s : ranked) {
            if (s != null && !picked.contains(s)) picked.add(s);
        }
        // 按句子在原文中的先后顺序输出，引用读起来才连贯
        picked.sort((a, b) -> Integer.compare(sentences.indexOf(a), sentences.indexOf(b)));

        JSONArray quotes = new JSONArray();
        for (String s : picked) quotes.put(s);

        String answer;
        if (quotes.length() > 0) {
            answer = "智能答疑暂不可用，以下是课堂转写中与「" + clip(question, 30)
                    + "」最相关的原文句子，请结合课件与老师的原话核对。";
        } else {
            answer = "这段课堂转写里没有找到与问题直接相关的内容。可以换个关键词（例如用老师反复提到的术语），"
                    + "或补充更多课堂原文后再问；重要结论建议直接向老师确认。";
        }
        o.put("answer", answer);
        o.put("quotes", quotes);
        o.put("_degraded", true);
        o.put("_degradedReason", "智能答疑服务暂不可用，当前为原文句子检索结果");
        return o;
    }

    /** 从问题中抽取检索词：中文二元组 + 英文/数字词，去掉高频疑问模板二元组。 */
    private List<String> studyQueryTerms(String question) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        if (question == null) return new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9+\\-]{1,}").matcher(question);
        while (m.find()) terms.add(m.group());

        String compact = question.replaceAll("[\\p{P}\\p{Space}]+", "");
        String[] stopBigrams = {"什么", "怎么", "为什", "哪些", "请问", "一下", "这个", "那个",
                "可以", "我们", "你们", "他们", "需要", "多少", "为什", "么是", "是什", "如何"};
        for (int i = 0; i < compact.length() - 1 && terms.size() < 24; i++) {
            String b = compact.substring(i, i + 2);
            boolean stop = false;
            for (String sb : stopBigrams) {
                if (b.equals(sb)) { stop = true; break; }
            }
            if (!stop) terms.add(b);
        }
        return new ArrayList<>(terms);
    }

    /** 去除标点、空白并转小写，用于「引用是否逐字来自原文」的可核验比对。 */
    private String normalizeForGround(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\p{P}\\p{Z}]+", "").toLowerCase();
    }

    /**
     * 拨打前降级模板：模型不可用时仍按通话目标的关键词给场景化问题，
     * 而不是返回一句「服务不可用」。模板只给通用流程，不涉及任何虚构事实。
     */
    private JSONObject escortPrepFallback() {
        JSONObject o = new JSONObject();
        o.put("opening", ESCORT_DEFAULT_OPENING);
        // 不做关键词推断时给跨场景通用的一组菜单预判与问题，覆盖编号/时限/凭证三个高风险点
        JSONArray menu = new JSONArray()
                .put("欢迎致电，普通话服务请按 1")
                .put("业务咨询请按 0 转人工")
                .put("人工坐席忙，继续等待请稍候");
        JSONArray questions = new JSONArray()
                .put("请问本次业务的工单编号或受理编号是多少？")
                .put("请告诉我具体的办理截止时间和所需材料。")
                .put("涉及的费用或金额一共是多少？能否短信确认？")
                .put("刚才说的处理结果和承诺时限，能发条短信给我吗？")
                .put("如果到期未处理，我应该拨打哪个电话、报哪个编号跟进？");
        JSONArray fields = new JSONArray()
                .put("客服工号").put("工单/订单编号").put("金额").put("办理截止时间")
                .put("对方机构名称").put("回拨电话");
        JSONArray tips = new JSONArray()
                .put("开免提，用另一台设备打开本工具实时转写")
                .put("编号、金额、时间逐字记录并向对方复述确认")
                .put("结束后立即粘贴短信或笔记，用「挂机后整理」生成跟进文本");
        o.put("menuPredictions", menu);
        o.put("questions", questions);
        o.put("recordFields", fields);
        o.put("textRequest", ESCORT_DEFAULT_TEXT_REQUEST);
        o.put("tips", tips);
        o.put("_degraded", true);
        o.put("_degradedReason", "智能生成暂不可用，已提供通用电话准备模板");
        return o;
    }

    /**
     * 挂机后降级整理：纯正则抽取编号/金额/日期/电话，
     * 再从包含动作关键词的句子里拼待办；不做任何语义推断，因此不会幻觉。
     */
    private JSONObject escortExtractFallback(String notes) {
        String text = notes == null ? "" : notes;
        JSONObject o = new JSONObject();
        o.put("org", "");

        java.util.regex.Matcher ticket = java.util.regex.Pattern
                .compile("(?:工单号?|单号|订单号|案件编号|受理编号|编号)[是为：:\\s]*([A-Za-z0-9\\-]{5,})")
                .matcher(text);
        o.put("ticketNo", ticket.find() ? ticket.group(1) : "");

        java.util.regex.Matcher amount = java.util.regex.Pattern
                .compile("\\d+(?:\\.\\d{1,2})?\\s*(?:万元|元|块)").matcher(text);
        o.put("amount", amount.find() ? amount.group().replaceAll("\\s+", "") : "");

        java.util.regex.Matcher deadline = java.util.regex.Pattern
                .compile("(?:\\d{4}\\s*[-/年]\\s*)?\\d{1,2}\\s*[-/月]\\s*\\d{1,2}\\s*[日号]?"
                        + "|(?:今天|明天|后天|本周[一二三四五日天]?|下周[一二三四五日天]?|\\d+\\s*个?工作日)(?:[之前以内]+)?")
                .matcher(text);
        o.put("deadline", deadline.find() ? deadline.group().replaceAll("\\s+", "") : "");

        java.util.regex.Matcher phone = java.util.regex.Pattern
                .compile("1[3-9]\\d{9}|0\\d{2,3}-?\\d{7,8}").matcher(text);
        o.put("contact", phone.find() ? phone.group() : "");

        JSONArray facts = new JSONArray();
        JSONArray todos = new JSONArray();
        for (String rawLine : text.split("[\\r\\n。；;！!？?]+")) {
            String line = rawLine.replaceAll("\\s+", " ").trim();
            if (line.length() < 4) continue;
            if (facts.length() < 6) facts.put(line.length() > 60 ? line.substring(0, 60) : line);
            if (line.matches(".*(尽快|之前|以内|截止|记得|需要|重新|提交|还款|缴费|取药|复诊|办理|确认|联系|补交|上传).*")
                    && todos.length() < 6) {
                todos.put(line.length() > 80 ? line.substring(0, 80) : line);
            }
        }
        o.put("keyFacts", facts);
        o.put("todos", todos);

        StringBuilder follow = new StringBuilder("【电话沟通跟进】您好，关于本次沟通，我记录的信息如下：");
        if (!o.optString("ticketNo").isEmpty()) follow.append("编号 ").append(o.getString("ticketNo")).append("；");
        if (!o.optString("deadline").isEmpty()) follow.append("时限 ").append(o.getString("deadline")).append("；");
        if (!o.optString("amount").isEmpty()) follow.append("金额 ").append(o.getString("amount")).append("；");
        follow.append("以上如有出入请以短信回复更正。我的诉求是：【请补充你要对方做的事】。"
                + "因我是听障人士，后续请优先通过短信或文字消息联系，谢谢。");
        o.put("followUpText", follow.toString());
        o.put("_degraded", true);
        o.put("_degradedReason", "智能整理暂不可用，以下为本地规则抽取，请逐字核对");
        return o;
    }

    /**
     * 把模型返回的教练结果收敛成稳定结构：字段齐备、数组有界、单项有长上限。
     *
     * 模型偶尔会返回超长文本或非数组字段，直接透传会撑破前端布局，
     * 所以这里统一做裁剪。
     */
    private JSONObject normalizeCoach(JSONObject parsed) {
        JSONObject o = new JSONObject();
        o.put("clarify", normalizeStringArray(parsed.optJSONArray("clarify"), 4, 80));
        o.put("missed", normalizeStringArray(parsed.optJSONArray("missed"), 4, 40));
        o.put("strategy", normalizeStringArray(parsed.optJSONArray("strategy"), 3, 60));
        o.put("risk", normalizeStringArray(parsed.optJSONArray("risk"), 4, 60));
        return o;
    }

    private JSONArray normalizeStringArray(JSONArray src, int maxItems, int maxLen) {
        JSONArray arr = new JSONArray();
        if (src == null) return arr;
        for (int i = 0; i < src.length() && arr.length() < maxItems; i++) {
            String v = src.optString(i, "").trim();
            if (v.isEmpty()) continue;
            if (v.length() > maxLen) v = v.substring(0, maxLen);
            arr.put(v);
        }
        return arr;
    }

    /** 空对话的占位教练结果。 */
    private String emptyCoachResult() {
        JSONObject o = new JSONObject();
        o.put("clarify", new JSONArray());
        o.put("missed", new JSONArray());
        o.put("strategy", new JSONArray());
        o.put("risk", new JSONArray());
        o.put("_empty", true);
        return o.toString();
    }

    /**
     * 降级教练：完全不走大模型，纯规则抽取。
     *
     * 取舍：宁可少给也不能编。risk 只摘录原文中真实出现的
     * 金额、时间、日期、地点、电话、证件号——这些恰恰是听障用户
     * 最容易漏听、最需要二次确认的信息，摘录不存在幻觉风险。
     * clarify 与 strategy 是与场景绑定的通用建议，不做事实断言。
     */
    private String buildDegradedCoach(String transcript, String scene) {
        String safe = transcript == null ? "" : transcript.trim();
        JSONObject o = new JSONObject();

        JSONArray risk = new JSONArray();
        addUnique(risk, extractFirst(MONEY_PATTERN, safe));
        addUnique(risk, extractFirst(PHONE_PATTERN, safe));
        addUnique(risk, extractFirst(DATE_PATTERN, safe));
        addUnique(risk, extractTime(safe));
        addUnique(risk, extractPlace(safe));
        o.put("risk", limitArray(risk, 4));

        JSONArray clarify = new JSONArray();
        // 降级也不该只是套话。听障用户最怕的就是数字听岔，
        // 所以把原文里真实抽到的金额/号码/时间拼成「复述确认」式追问——
        // 每个数字都来自原文，不引入任何模型推断，零幻觉风险。
        // 抽不到具体信息时才回落到场景通用问句，保证任何输入都有可说的话。
        String money = extractFirst(MONEY_PATTERN, safe);
        if (!money.isBlank()) addUnique(clarify, "刚才说的费用是" + money + "，我记对了吗？");
        String phone = extractFirst(PHONE_PATTERN, safe);
        if (!phone.isBlank()) addUnique(clarify, "号码是" + phone + "，方便再说一遍确认吗？");
        String time = extractTime(safe);
        if (!time.isBlank()) addUnique(clarify, "时间是" + time + "，我记的对吗？");
        // 只有一条真实追问都没有时，才回落到场景通用问句。
        // 有料就只说有料的——为了凑够 3 条再塞一句「麻烦您再说一遍」，
        // 反而会把前面锚定原文的建议稀释成套话。
        if (clarify.length() == 0) {
            for (String q : sceneClarifyQuestions(scene)) addUnique(clarify, q);
        }
        o.put("clarify", limitArray(clarify, 3));

        JSONArray missed = new JSONArray();
        // 诉求优先取拼接文本里的「诉求：」摘要——那是识别阶段已经抽好的结论，
        // 比在原话里重新找祈使句准得多；没有摘要时才退回规则抽取。
        List<String> requests = extractKeyRequests(safe);
        if (requests.isEmpty()) {
            String request = extractKeyRequest(safe);
            if (!request.isBlank()) requests.add(request);
        }
        for (String request : requests) {
            if (missed.length() >= 2) break;
            missed.put("对方提到「" + clip(request, 20) + "」，确认一下是否已经落实");
        }
        o.put("missed", missed);

        JSONArray strategy = new JSONArray();
        strategy.put(sceneStrategy(scene));
        o.put("strategy", strategy);

        o.put("_degraded", true);
        o.put("_degraded_reason", "大模型不可用，已改用规则抽取关键信息");
        return o.toString();
    }

    /** 取首个匹配片段，找不到返回空串。 */
    private String extractFirst(Pattern pattern, String text) {
        if (text == null || text.isBlank()) return "";
        Matcher m = pattern.matcher(text);
        if (!m.find()) return "";
        String hit = m.group().trim();
        return hit.isEmpty() ? "" : clip(hit, 30);
    }

    /**
     * 取出拼接文本里各轮的「诉求：」片段。
     *
     * 会话文本由 joinTranscript 拼成，每轮识别摘要的 key_request 会以
     * 「诉求：」开头单独成行。识别阶段已经把这些诉求抽好了，
     * 教练直接复用即可，不必在原话里重新找祈使句。
     *
     * @param text 拼接后的会话文本
     * @return 去重后的诉求列表
     */
    private List<String> extractKeyRequests(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (!t.startsWith("诉求：")) continue;
            String v = t.substring("诉求：".length()).trim();
            if (!v.isEmpty() && !out.contains(v)) out.add(v);
        }
        return out;
    }

    /** 去重追加，空串不追加。 */
    private void addUnique(JSONArray arr, String value) {
        if (value == null || value.isBlank()) return;
        for (int i = 0; i < arr.length(); i++) {
            if (value.equals(arr.optString(i, ""))) return;
        }
        arr.put(value);
    }

    /** 截断字符串。 */
    private String clip(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    /** 限制数组长度。 */
    private JSONArray limitArray(JSONArray src, int max) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < src.length() && arr.length() < max; i++) arr.put(src.opt(i));
        return arr;
    }

    // ==================== V4.5 拍照读药 / 读单据（视觉理解） ====================

    /** 视觉图片 data URL 字符上限（约 6MB base64；前端会先压缩到 1280px JPEG）。 */
    private static final int VISION_IMAGE_MAX_CHARS = 8_000_000;
    /** 视觉调用读超时：图片上传 + 多模态推理比纯文本慢，给 60 秒独立预算。 */
    private static final Duration VISION_TIMEOUT = Duration.ofSeconds(60);
    /** 面对面翻译读超时：单句短文本，25 秒足够。 */
    private static final Duration TRANSLATE_TIMEOUT = Duration.ofSeconds(25);

    /**
     * 拍照读药 / 读单据 / 读通知：把前端压缩后的图片交给视觉模型，
     * 返回统一结构的 JSON 字符串（title/summary/items/warnings）。
     * 与学习类接口同一原则：任何上游失败都回落为带 _degraded 的合法 JSON，
     * 由前端展示重试入口，而不是把异常抛给控制器。
     */
    public String visionRead(String imageDataUrl, String kind, String hint) {
        String dataUrl = imageDataUrl == null ? "" : imageDataUrl.trim();
        String safeKind = normalizeVisionKind(kind);
        String safeHint = clip(hint == null ? "" : hint.trim(), 200);
        if (dataUrl.isEmpty()) {
            return visionFallback(safeKind, "没有收到图片");
        }
        if (dataUrl.length() > VISION_IMAGE_MAX_CHARS) {
            return visionFallback(safeKind, "图片过大，请重新拍摄或压缩后再试");
        }
        Endpoint ep = resolveVisionEndpoint();
        if (ep == null) {
            return visionFallback(safeKind, "视觉模型未配置可用的 API Key");
        }
        try {
            String content = callVisionOnce(ep, buildVisionPrompt(safeKind, safeHint), dataUrl);
            JSONObject parsed = parseJsonSafely(content);
            if (parsed != null) {
                return normalizeVision(parsed, safeKind).toString();
            }
            log.warn("视觉识别返回内容不是合法 JSON，使用降级结构");
        } catch (Exception e) {
            log.warn("视觉识别调用失败，返回降级结果: {}", describeError(e));
        }
        return visionFallback(safeKind, "视觉服务暂时不可用，请稍后重试或换一张更清晰的照片");
    }

    /**
     * 选择视觉模型端点：优先用 baidu.llm.vision-* 专用配置；
     * 否则从已配置供应商链里找智谱（bigmodel.cn）兼容端点——GLM-4V 与文本对话
     * 同端点同 Key，仅模型名不同。都没有则返回 null，由上层降级。
     */
    private Endpoint resolveVisionEndpoint() {
        String visionKey = qianfanConfig.getVisionApiKey();
        String visionUrl = qianfanConfig.getVisionBaseUrl();
        String visionModel = qianfanConfig.getVisionModel();
        if (visionKey != null && !visionKey.isBlank()
                && visionUrl != null && !visionUrl.isBlank()
                && visionModel != null && !visionModel.isBlank()) {
            return new Endpoint("视觉模型", visionUrl.trim(), visionKey.trim(),
                    visionModel.trim(), List.of());
        }
        String model = (visionModel == null || visionModel.isBlank()) ? "glm-4v-flash" : visionModel.trim();
        for (Endpoint ep : providerCandidates()) {
            if (ep.baseUrl() != null && ep.baseUrl().contains("bigmodel.cn")) {
                return new Endpoint(ep.name() + "视觉", ep.baseUrl(), ep.apiKey(), model, List.of());
            }
        }
        return null;
    }

    /**
     * 发起一次多模态视觉请求：user 消息 content 为 text + image_url 两段数组。
     * 视觉模型不强制 json_object 响应模式（部分视觉模型不支持该参数），
     * 改为在提示词中严格约束只输出 JSON。慢失败同样不打开全局熔断。
     */
    private String callVisionOnce(Endpoint ep, String prompt, String dataUrl) throws Exception {
        if (isUpstreamBlocked()) {
            throw new IllegalStateException("上游服务暂时不可用（熔断冷却中）");
        }
        JSONObject requestBody = new JSONObject();
        requestBody.put("model", ep.model());
        requestBody.put("temperature", 0.2);

        JSONArray messages = new JSONArray();
        JSONObject userMsg = new JSONObject();
        userMsg.put("role", "user");
        JSONArray content = new JSONArray();
        JSONObject textPart = new JSONObject();
        textPart.put("type", "text");
        textPart.put("text", prompt);
        JSONObject imagePart = new JSONObject();
        imagePart.put("type", "image_url");
        JSONObject imageUrl = new JSONObject();
        imageUrl.put("url", dataUrl);
        imagePart.put("image_url", imageUrl);
        content.put(textPart);
        content.put(imagePart);
        userMsg.put("content", content);
        messages.put(userMsg);
        requestBody.put("messages", messages);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(ep.baseUrl()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + ep.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                .timeout(VISION_TIMEOUT)
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            String[] explained = explainHttpFailure(response.statusCode(), response.body());
            throw new IllegalStateException(explained[0] + " [" + explained[1] + "]");
        }
        JSONObject respJson = new JSONObject(response.body());
        JSONArray choices = respJson.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new IllegalStateException("返回 choices 为空");
        JSONObject message = choices.getJSONObject(0).optJSONObject("message");
        if (message == null) throw new IllegalStateException("返回 message 为空");
        String out = message.optString("content", "");
        if (out.isBlank()) throw new IllegalStateException("返回 content 为空");
        closeCircuit();
        return out;
    }

    private String buildVisionPrompt(String kind, String hint) {
        String focus;
        if ("receipt".equals(kind)) {
            focus = "当前是单据/票据：优先提取商户或单位、日期、总金额、支付方式、收费项目与数量；";
        } else if ("document".equals(kind)) {
            focus = "当前是通知/文件/其他文字资料：优先提取标题、关键时间地点、要求事项、联系方式；";
        } else {
            focus = "当前是药品包装或说明书：优先提取药品通用名、用法用量、饭前/饭后、每日次数与单次剂量、"
                    + "禁忌、不良反应、注意事项、有效期（若可见）；剂量数字看不清时绝对不要猜；";
        }
        return "你是听障人士的随身读图助手。用户会拍下药品包装、说明书、单据、通知等实物照片。"
                + "请只依据图片中真实可辨认的文字与信息输出；看不清或图片中没有的内容必须留空，"
                + "严禁臆造药品名、剂量、金额、日期或医嘱。" + focus
                + (hint.isEmpty() ? "" : "用户补充说明（可能有助于定位，但不能替代图片事实）：" + hint + "。")
                + "输出要求：严格只返回纯 JSON（不要 markdown 代码块），结构为 "
                + "{\"kind\":\"medicine|receipt|document\",\"title\":\"最核心的名称或标题，20字以内\","
                + "\"summary\":\"用大白话写的80字以内摘要，要适合直接朗读给听障用户听\","
                + "\"items\":[{\"label\":\"字段名（如 用法用量/金额/日期），12字以内\",\"value\":\"识别到的内容，120字以内\"}],"
                + "\"warnings\":[\"需要特别提醒的安全事项，如 具体用药请遵医嘱、剂量看不清请核对纸质说明书或咨询药师\"]}。"
                + "items 最多 10 条，按重要性排序；warnings 最多 5 条。";
    }

    private JSONObject normalizeVision(JSONObject p, String kind) {
        String title = clip(p.optString("title", "").trim(), 40);
        String summary = clip(p.optString("summary", "").trim(), 300);

        JSONArray items = new JSONArray();
        JSONArray rawItems = p.optJSONArray("items");
        if (rawItems != null) {
            for (int i = 0; i < rawItems.length() && items.length() < 10; i++) {
                JSONObject it = rawItems.optJSONObject(i);
                if (it == null) continue;
                String label = clip(it.optString("label", "").trim(), 24);
                String value = clip(it.optString("value", "").trim(), 240);
                if (label.isEmpty() && value.isEmpty()) continue;
                if (label.isEmpty()) label = "内容";
                JSONObject norm = new JSONObject();
                norm.put("label", label);
                norm.put("value", value);
                items.put(norm);
            }
        }

        JSONArray warnings = new JSONArray();
        JSONArray rawWarnings = p.optJSONArray("warnings");
        if (rawWarnings != null) {
            for (int i = 0; i < rawWarnings.length() && warnings.length() < 5; i++) {
                String w = clip(rawWarnings.optString(i, "").trim(), 200);
                if (!w.isEmpty()) warnings.put(w);
            }
        }

        if (title.isEmpty() && items.length() > 0) {
            title = items.getJSONObject(0).optString("value", "识别结果");
        }
        if (title.isEmpty()) title = visionKindLabel(kind);

        JSONObject o = new JSONObject();
        o.put("kind", kind);
        o.put("title", title);
        o.put("summary", summary.isEmpty() ? "已识别图片内容，请查看下方明细并与原件核对。" : summary);
        o.put("items", items);
        o.put("warnings", warnings);
        o.put("_degraded", false);
        return o;
    }

    private String visionFallback(String kind, String reason) {
        JSONObject o = new JSONObject();
        o.put("kind", kind);
        o.put("title", visionKindLabel(kind) + "识别未完成");
        o.put("summary", "这次没能读出图片内容，请重新拍照（对准、光线充足、避免反光）后再试；"
                + "涉及用药剂量或金额的信息，请以纸质原件和医生、药师或柜台人员的当面答复为准。");
        o.put("items", new JSONArray());
        o.put("warnings", new JSONArray());
        o.put("_degraded", true);
        o.put("_degradedReason", clip(reason, 120));
        return o.toString();
    }

    private String normalizeVisionKind(String kind) {
        if (kind == null) return "medicine";
        return switch (kind.trim().toLowerCase()) {
            case "receipt", "bill", "invoice" -> "receipt";
            case "document", "doc", "notice" -> "document";
            default -> "medicine";
        };
    }

    private String visionKindLabel(String kind) {
        return switch (kind) {
            case "receipt" -> "单据票据";
            case "document" -> "文字资料";
            default -> "药品说明";
        };
    }

    // ==================== V4.5 面对面翻译 ====================

    /**
     * 面对面翻译：外语文本 → 中文，或中文 → 指定外语。
     * 返回 {original, translated, sourceLang, targetLang, _degraded?} 的 JSON 字符串；
     * 失败时把原文回填到 translated，保证前端朗读与沟通不中断。
     */
    public String translate(String text, String sourceLang, String targetLang) {
        String safeText = clip(text == null ? "" : text.trim(), 2000);
        String source = normalizeLang(sourceLang, "auto");
        String target = normalizeLang(targetLang, "zh");
        if (safeText.isEmpty()) {
            return translateFallback("", source, target, "没有需要翻译的内容");
        }
        if (!"auto".equals(source) && source.equals(target)) {
            JSONObject same = baseTranslate(safeText, source, target);
            same.put("translated", safeText);
            same.put("_degraded", false);
            return same.toString();
        }
        try {
            String content = callTextChainOnce(safeText, buildTranslatePrompt(source, target), TRANSLATE_TIMEOUT);
            JSONObject parsed = parseJsonSafely(content);
            if (parsed != null) {
                String translated = clip(parsed.optString("translated", "").trim(), 2000);
                if (!translated.isEmpty()) {
                    JSONObject o = baseTranslate(safeText, source, target);
                    o.put("translated", translated);
                    String detected = normalizeLang(parsed.optString("sourceLang", source), source);
                    o.put("sourceLang", detected);
                    o.put("_degraded", false);
                    return o.toString();
                }
            }
        } catch (Exception e) {
            log.warn("面对面翻译调用失败，返回降级结果: {}", describeError(e));
        }
        return translateFallback(safeText, source, target, "翻译服务暂时不可用");
    }

    /** 翻译等短文本能力使用的供应商链：逐供应商/模型尝试一次，确定性失败立即切换。 */
    private String callTextChainOnce(String userText, String systemPrompt, Duration timeout) throws Exception {
        if (isUpstreamBlocked()) {
            throw new IllegalStateException("上游服务暂时不可用（熔断冷却中）");
        }
        List<Endpoint> endpoints = providerCandidates();
        Exception last = null;
        for (Endpoint ep : endpoints) {
            for (String model : modelsOf(ep)) {
                try {
                    String content = callErnieWithPrompt(userText, systemPrompt, ep, model, timeout);
                    closeCircuit();
                    return content;
                } catch (Exception e) {
                    last = e;
                    if (!isRetryable(e)) break;
                }
            }
        }
        if (last != null) throw last;
        throw new IllegalStateException("未配置可用的大模型供应商");
    }

    private String buildTranslatePrompt(String source, String target) {
        return "你是听障人士面对面沟通的口译员。请把用户给出的文字在中文与目标语言之间翻译。"
                + "译文要口语化、简短、礼貌，适合直接朗读给对方听；不要添加解释、拼音、注释或原文之外的内容。"
                + "源语言代码：" + source + "（auto 表示自动识别）；目标语言代码：" + target + "。"
                + "语言代码取值：zh=简体中文，en=英语，ja=日语，ko=韩语，fr=法语，es=西班牙语，de=德语，ru=俄语。"
                + "严格只返回纯 JSON（不要 markdown 代码块）："
                + "{\"translated\":\"译文\",\"sourceLang\":\"实际识别到的源语言代码\"}";
    }

    private String normalizeLang(String lang, String fallback) {
        if (lang == null) return fallback;
        String l = lang.trim().toLowerCase();
        if (l.isEmpty()) return fallback;
        if ("auto".equals(l)) return "auto".equals(fallback) ? "auto" : fallback;
        if (l.startsWith("zh")) return "zh";
        if (List.of("en", "ja", "ko", "fr", "es", "de", "ru").contains(l)) return l;
        return fallback;
    }

    private JSONObject baseTranslate(String text, String source, String target) {
        JSONObject o = new JSONObject();
        o.put("original", text);
        o.put("sourceLang", source);
        o.put("targetLang", target);
        return o;
    }

    private String translateFallback(String text, String source, String target, String reason) {
        JSONObject o = baseTranslate(text, source, target);
        // 降级时回填原文：至少让用户能把已输入的文字展示/朗读出来
        o.put("translated", text);
        o.put("_degraded", true);
        o.put("_degradedReason", clip(reason, 120));
        return o.toString();
    }

    /** 场景绑定的通用追问建议。 */
    private List<String> sceneClarifyQuestions(String scene) {
        return switch (scene == null ? "daily" : scene) {
            case "medical" -> List.of(
                    "请问这个检查结果大概要多久能出来？",
                    "需要空腹吗？下次复查是什么时间？",
                    "这个药一天吃几次，饭前还是饭后？");
            case "bank" -> List.of(
                    "这笔业务需要带身份证和银行卡吗？",
                    "手续费是多少，转账多久能到账？",
                    "验证码可以告诉别人吗，遇到可疑转账怎么中止？");
            case "shopping" -> List.of(
                    "这个价格是最终价吗，还有别的优惠吗？",
                    "可以退换吗？退换的期限是多久？",
                    "如果要发票，怎么开？");
            case "delivery" -> List.of(
                    "我的快递放在哪里，取件码是多少？",
                    "大概什么时候能送到，可以改地址吗？",
                    "包裹破损或餐品有问题，怎么拍照申请赔偿？");
            case "transport" -> List.of(
                    "请问这个车到哪里下车最方便？",
                    "大概需要多长时间，堵不堵车？",
                    "票价多少，可以扫码吗？");
            case "government" -> List.of(
                    "请问需要准备哪些材料？",
                    "办理流程是什么，还需要再跑几趟？",
                    "最晚什么时候能办好？");
            default -> List.of(
                    "麻烦您再说一遍可以吗？",
                    "这件事我需要确认一下，具体是指什么？",
                    "接下来需要我做什么？");
        };
    }

    /** 场景绑定的通用改进策略。 */
    private String sceneStrategy(String scene) {
        return switch (scene == null ? "daily" : scene) {
            case "medical" -> "记不住医嘱就当场复述一遍确认，让对方把药名写下来";
            case "bank" -> "转账前核对收款人姓名与金额，验证码绝不告诉任何人，可疑交易先问柜台";
            case "shopping" -> "付款前把总价、优惠与退换规则三件事一次问清";
            case "delivery" -> "取件码、地址和预计送达时间用文字确认，破损先拍照再谈赔付";
            case "transport" -> "上车前先确认目的地和下车点，避免坐过站";
            case "government" -> "把所需材料记成清单，逐项打勾再离开窗口";
            default -> "重要的数字当场复述确认，比事后回忆更可靠";
        };
    }
}