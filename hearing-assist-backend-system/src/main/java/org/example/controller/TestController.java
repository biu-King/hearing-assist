package org.example.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.service.LLMService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.example.service.SpeechService;
import org.json.JSONObject;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 测试控制器。
 * 用于快速验证 ASR 与 LLM 两条链路是否通畅，以及 ASR→LLM 端到端串联。
 *
 * 调用示例：
 *   ASR：        GET http://localhost:8080/api/test/asr?filePath=D:/test.wav
 *   LLM：        GET http://localhost:8080/api/test/llm?text=你好今天下午三点去医院复诊
 *   端到端：     GET http://localhost:8080/api/test/asr-and-summarize?filePath=D:/test.wav
 *
 * 设计说明：
 *   /llm 和 /asr-and-summarize 返回 ResponseEntity<JSONObject>，配合 produces = APPLICATION_JSON_VALUE，
 *   直接向前端输出标准 JSON 对象，前端 axios 拿到即为 JS 对象，无需二次 parse。
 *   注意：项目依赖的 org.json 为 20160810 老版本，JSONObject 未实现 Map、也无标准 getter，
 *   Jackson 默认无法正确序列化它，因此由 org.example.config.JsonConfig 注册了专用序列化器。
 */
@Slf4j
@RestController
@RequestMapping("/api/test")
@RequiredArgsConstructor
// P1 修复：联调接口默认禁用，仅在显式开启 app.test-endpoints.enabled=true 时加载，
// 避免生产环境暴露无鉴权的任意路径识别入口。本地联调可用 --app.test-endpoints.enabled=true 启动。
@ConditionalOnProperty(prefix = "app.test-endpoints", name = "enabled", havingValue = "true")
public class TestController {

    /** ASR 失败时返回文本的前缀，用于端到端串联时识别 */
    private static final String ASR_FAIL_PREFIX = "识别失败";

    /** 语音识别服务（ASR → 文本）。 */
    private final SpeechService speechService;

    /** 大模型结构化摘要服务（文本 → 结构化 JSON）。 */
    private final LLMService llmService;

    /**
     * 语音识别测试接口。
     * 将传入音频文件识别后直接返回文字字符串。
     */
    @GetMapping("/asr")
    public String asr(@RequestParam String filePath) {
        return speechService.recognizeAudio(filePath);
    }

    /**
     * 大模型摘要测试接口。
     * 接收一段文本（通常来自 ASR），调用百度文心一言提取结构化信息。
     * 返回标准 JSON 对象，前端 axios 无需二次 parse。
     *
     * @param text 待摘要的文本
     * @return 结构化 JSON：{summary, time, place, key_request, todos, reply_suggestions[, _mock]}
     */
    @GetMapping(value = "/llm", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> llm(@RequestParam String text) {
        JSONObject body = toJsonObject(llmService.summarize(text), null);
        return ResponseEntity.ok(body);
    }

    /**
     * 端到端联调接口：ASR → LLM 一站式串联。
     *
     * 流程：
     *   1. 调用 ASR 拿到转写文本；
     *   2. 若 ASR 失败（返回值以 "识别失败" 开头），直接把错误包装成 JSON 返回；
     *   3. 若 ASR 成功，把文本送入 LLM，返回结构化 JSON。
     *
     * @param filePath 音频文件绝对路径
     * @return 标准 JSON：ASR 失败时 {error, source:"asr", filePath}；
     *         LLM 异常时 {raw, parse_error, source:"llm", transcript}
     */
    @GetMapping(value = "/asr-and-summarize", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> asrAndSummarize(@RequestParam String filePath) {
        log.info("端到端串联开始, filePath={}", filePath);

        // 第一步：ASR
        String transcript = speechService.recognizeAudio(filePath);
        if (transcript == null || transcript.startsWith(ASR_FAIL_PREFIX)) {
            log.warn("端到端串联：ASR 失败, filePath={}, transcript={}", filePath, transcript);
            JSONObject err = new JSONObject();
            err.put("error", transcript == null ? "ASR 返回 null" : transcript);
            err.put("source", "asr");
            err.put("filePath", filePath);
            return ResponseEntity.ok(err);
        }
        log.info("端到端串联：ASR 成功, transcript={}", transcript);

        // 第二步：LLM 摘要
        JSONObject body = toJsonObject(llmService.summarize(transcript), transcript);
        return ResponseEntity.ok(body);
    }

    /**
     * 把 LLM 返回的字符串安全地包装成 JSONObject。
     * 解析失败时包一层 {raw, parse_error, source:"llm"}，保证接口不抛异常、前端总能拿到 JSON。
     *
     * @param content    LLMService 返回的字符串（应为 JSON）
     * @param transcript 关联的 ASR 转写文本，作为 trace 字段附在结果中（null 不写）
     * @return 一定可被序列化的 JSONObject
     */
    private JSONObject toJsonObject(String content, String transcript) {
        if (content == null || content.isBlank()) {
            JSONObject err = new JSONObject();
            err.put("error", "LLM 返回为空");
            err.put("source", "llm");
            if (transcript != null) {
                err.put("transcript", transcript);
            }
            return err;
        }
        try {
            JSONObject parsed = new JSONObject(content);
            if (transcript != null) {
                parsed.put("transcript", transcript);
            }
            return parsed;
        } catch (Exception e) {
            log.warn("LLM 返回内容无法解析为 JSON, content={}, error={}", content, e.getMessage());
            JSONObject wrap = new JSONObject();
            wrap.put("raw", content);
            wrap.put("parse_error", e.getMessage());
            wrap.put("source", "llm");
            if (transcript != null) {
                wrap.put("transcript", transcript);
            }
            return wrap;
        }
    }
}
