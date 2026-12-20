package org.example.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.CommunicationRecord;
import org.example.entity.Conversation;
import org.example.entity.User;
import org.example.mapper.CommunicationRecordMapper;
import org.example.service.ConversationService;
import org.example.service.LLMService;
import org.example.service.LogService;
import org.example.service.MaskService;
import org.example.service.SpeechService;
import org.example.service.TermCorrectionService;
import org.example.service.UserService;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.example.support.UserFacingError;

import java.io.File;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 沟通记录业务控制器。
 *
 * 提供三个正式接口（区别于 /api/test 下的联调接口）：
 *   1. POST   /api/communication/upload        上传音频 → ASR → 大模型摘要 → 落库
 *   2. GET    /api/communication/history       查询当前用户的历史记录（按时间倒序）
 *   3. DELETE /api/communication/record/{id}   删除当前用户的一条记录
 *
 * 身份一律取自 HttpSession（键为 userId，与 UserController 登录时写入的一致），
 * 不接受前端传入的 userId——否则任何人都能借由伪造该参数读写他人记录（越权）。
 *
 * 统一返回结构：{ code: 0成功/1失败, msg: 提示, data: 业务数据 }
 * 返回类型为 ResponseEntity&lt;JSONObject&gt; + produces = APPLICATION_JSON_VALUE，
 * 由 org.example.config.JsonConfig 注册的序列化器负责正确输出。
 */
@Slf4j
@RestController
@RequestMapping("/api/communication")
@RequiredArgsConstructor
public class CommunicationController {

    /** 会话中保存当前用户ID的键（与 UserController.SESSION_USER_ID 保持一致） */
    private static final String SESSION_USER_ID = "userId";

    /** 语音识别服务 */
    private final SpeechService speechService;

    /** 大模型结构化摘要服务 */
    private final LLMService llmService;

    /** 沟通记录 Mapper */
    private final CommunicationRecordMapper recordMapper;

    /** 用户服务（用于校验会话对应用户是否仍然可用） */
    private final UserService userService;

    /** 系统日志服务（板块六：关键动作留痕） */
    private final LogService logService;

    /** 会话聚合服务（M1） */
    private final ConversationService conversationService;

    /** 个人术语纠错服务（M2） */
    private final TermCorrectionService termCorrectionService;

    /** 敏感信息脱敏服务（M3） */
    private final MaskService maskService;

    /**
     * 上传音频并完成「识别 → 摘要 → 入库」。
     *
     * @param file    音频文件（前端录音后转好的 16k/单声道/16bit WAV），表单字段名 file
     * @param session 当前会话，记录归属的用户由此确定
     * @return 成功 {code:0, msg:"success", data:{recordId, transcript, summaryJson}}；
     *         识别失败 {code:1, msg:中文提示, data:{transcript:"", reason, retryable}}
     */
    @PostMapping(value = "/upload", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> upload(@RequestParam("file") MultipartFile file,
                                             @RequestParam(value = "language", required = false) String language,
                                             @RequestParam(value = "scene", required = false) String scene,
                                             @RequestParam(value = "pickup", required = false) String pickup,
                                             HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) {
            return fail(result, "尚未登录，请先登录");
        }
        File tempFile = null;
        try {
            if (file == null || file.isEmpty()) {
                return fail(result, "上传文件为空");
            }

            // 1. 落临时文件（AipSpeech 需要文件路径入参）
            tempFile = File.createTempFile("asr_upload_", ".wav");
            file.transferTo(tempFile);
            // 拾音方式归一：near（贴近说话）/ far（手机放桌上），非法值回落 near
            String safePickup = SpeechService.PICKUP_FAR.equalsIgnoreCase(pickup == null ? "" : pickup.trim())
                    ? SpeechService.PICKUP_FAR : SpeechService.PICKUP_NEAR;
            log.info("收到上传音频: name={}, size={}B, language={}, pickup={}",
                    file.getOriginalFilename(), file.getSize(), language, safePickup);

            // 2. ASR：按指定语种与拾音方式识别（M4），失败时返回结构化原因与「是否值得重试」
            SpeechService.AsrResult asr = speechService.recognize(tempFile.getAbsolutePath(), language, safePickup);
            if (!asr.success()) {
                log.warn("上传处理：ASR 失败, reason={}, retryable={}, message={}",
                        asr.reason(), asr.retryable(), asr.message());
                // 失败原因落库：控制台「调用失败 N 次」只给总数，不给原因，
                // 事后无法归因。这里记下机器可读的失败码与语种，
                // 后续就能回答「那 3 次失败分别是什么原因」。
                // 只记码不记原文，避免把敏感内容写进日志表。
                logService.record(LogService.ACTOR_SYSTEM, uid, null, "ASR_FAIL",
                        "reason=" + asr.reason() + " language=" + language
                                + " retryable=" + asr.retryable() + " message=" + asr.message());
                JSONObject data = new JSONObject();
                data.put("transcript", "");
                data.put("reason", asr.reason());
                data.put("retryable", asr.retryable());
                result.put("code", 1);
                result.put("msg", asr.message());
                result.put("data", data);
                return ResponseEntity.ok(result);
            }
            String rawText = asr.text();
            // 日志只写脱敏文本，原始语音与原文不落日志（M3）
            log.info("上传处理：ASR 成功, transcript={}", maskService.logSafe(rawText));

            // 3. M2 第一级纠错：个人词库确定性替换（别名 + 编辑距离≤1）
            TermCorrectionService.CorrectionResult correction = termCorrectionService.correct(rawText, uid);
            String correctedText = correction.text();

            // 4. M3 脱敏：展示文本用脱敏结果，原文单独保存供二次确认查看
            MaskService.MaskResult masked = maskService.mask(correctedText);

            // 5. M2 第二级纠错：把词表作为约束交给大模型（只改词表内的词）
            String termConstraint = termCorrectionService.buildTermConstraint(uid);
            String summaryJson = llmService.summarize(masked.masked(), termConstraint);
            // 摘要降级同样落库：与熔断剩余时间一起，构成「为什么这次没调模型」的完整解释。
            // 只记状态与原因码，不记摘要正文。
            if (summaryJson != null && summaryJson.contains("_degraded")) {
                logService.record(LogService.ACTOR_SYSTEM, uid, null, "LLM_DEGRADED",
                        "摘要改用规则抽取，scene=" + scene + " reason="
                                + extractDegradedReason(summaryJson));
            }

            // 6. M1 会话聚合：取得或创建本次沟通会话
            Conversation conversation = conversationService.getOrCreateOpen(uid, scene);

            // 7. 落库：原文与展示文本分列存储
            CommunicationRecord record = new CommunicationRecord();
            record.setUserId(uid);
            record.setConversationId(conversation.getId());
            // P2 修复：入库语种与实际 dev_pid 回落保持一致，非法值统一归一化为普通话
            String safeLanguage = language == null ? "MANDARIN" : language.toUpperCase();
            if (!SpeechService.DEV_PID_MAP.containsKey(safeLanguage)) {
                log.warn("非法语种参数 {}，已回落为 MANDARIN", safeLanguage);
                safeLanguage = "MANDARIN";
            }
            record.setLanguage(safeLanguage);
            // 拾音方式单独存一列：不写进 language，是为了让「分语种统计」仍然是干净的语种维度
            record.setPickupMode(safePickup);
            record.setTranscript(masked.masked());
            record.setRawText(rawText);
            record.setCorrectionsJson(correction.correctionsJson());
            record.setSummaryJson(summaryJson);
            record.setCreatedAt(LocalDateTime.now());
            recordMapper.insert(record);
            conversationService.attachRecord(conversation, masked.masked());

            log.info("上传处理：已入库, recordId={}, conversationId={}, corrections={}, masked={}",
                    record.getId(), conversation.getId(), correction.hits(), masked.hits());
            logService.record(LogService.ACTOR_USER, uid, null, "UPLOAD",
                    "沟通记录入库 recordId=" + record.getId() + " conversationId=" + conversation.getId());

            // 8. 组装返回：新增会话ID、纠错记录、脱敏提示
            JSONObject data = new JSONObject();
            data.put("recordId", record.getId());
            data.put("conversationId", conversation.getId());
            data.put("transcript", masked.masked());
            // P2 修复：不随上传响应直接回传未脱敏原文，仅给布尔标记，
            // 真正内容走 /api/ext/record/{id}/raw?confirm=true 二次确认接口
            data.put("hasRaw", rawText != null && !rawText.isEmpty());
            data.put("summaryJson", UserFacingError.sanitizePayload(summaryJson));
            data.put("correctionsJson", correction.correctionsJson());
            data.put("maskedTypes", new JSONArray(masked.types()));
            data.put("language", record.getLanguage());
            data.put("pickupMode", record.getPickupMode());
            result.put("code", 0);
            result.put("msg", "success");
            result.put("data", data);
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("上传处理异常", e);
            // 异常原文只进日志；用户看到的是一句能照着做的中文提示
            return fail(result, UserFacingError.of(e, "上传处理失败，请稍后重试"));
        } finally {
            if (tempFile != null && tempFile.exists() && !tempFile.delete()) {
                log.warn("临时文件删除失败: {}", tempFile.getAbsolutePath());
            }
        }
    }

    /**
     * 查询当前登录用户的历史沟通记录（按创建时间倒序），可按关键词筛选（板块三 · 搜索记录）。
     *
     * @param session 当前会话
     * @param keyword 关键词，可选；匹配转写文本或摘要 JSON
     * @return {code, msg, data:[{id, userId, transcript, summaryJson, createdAt}]}
     */
    @GetMapping(value = "/history", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> history(HttpSession session,
                                              @RequestParam(value = "keyword", required = false) String keyword,
                                              @RequestParam(value = "limit", required = false, defaultValue = "200") Integer limit) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) {
            return fail(result, "尚未登录，请先登录");
        }
        try {
            // 条数上限：早期实现全量 selectList，记录增长后单次响应会持续膨胀，
            // 弱网下（正是本系统的主要使用环境）首屏会被拖慢。默认取最近 200 条。
            int safeLimit = (limit == null || limit <= 0) ? 200 : Math.min(limit, 500);
            LambdaQueryWrapper<CommunicationRecord> qw = new LambdaQueryWrapper<CommunicationRecord>()
                    .eq(CommunicationRecord::getUserId, uid);
            if (keyword != null && !keyword.trim().isEmpty()) {
                String k = keyword.trim();
                qw.and(w -> w.like(CommunicationRecord::getTranscript, k)
                        .or().like(CommunicationRecord::getSummaryJson, k));
            }
            qw.orderByDesc(CommunicationRecord::getCreatedAt).orderByDesc(CommunicationRecord::getId)
                    .last("LIMIT " + safeLimit);
            List<CommunicationRecord> list = recordMapper.selectList(qw);

            JSONArray arr = new JSONArray();
            for (CommunicationRecord r : list) {
                JSONObject o = new JSONObject();
                o.put("id", r.getId());
                o.put("userId", r.getUserId());
                o.put("conversationId", r.getConversationId());
                o.put("language", r.getLanguage() == null ? "MANDARIN" : r.getLanguage());
                o.put("pickupMode", r.getPickupMode() == null ? SpeechService.PICKUP_NEAR : r.getPickupMode());
                o.put("transcript", r.getTranscript());
                o.put("summaryJson", UserFacingError.sanitizePayload(r.getSummaryJson()));
                o.put("correctionsJson", r.getCorrectionsJson() == null ? "[]" : r.getCorrectionsJson());
                o.put("hasRaw", r.getRawText() != null && !r.getRawText().isEmpty());
                o.put("createdAt", r.getCreatedAt() == null ? "" : r.getCreatedAt().toString());
                // F2：确认结果随列表返回，历史列表才能显示「已确认」徽标
                o.put("confirmResult", r.getConfirmResult() == null ? "" : r.getConfirmResult());
                o.put("confirmedAt", r.getConfirmedAt() == null ? "" : r.getConfirmedAt().toString());
                arr.put(o);
            }

            result.put("code", 0);
            result.put("msg", "success");
            result.put("data", arr);
            log.info("查询历史记录, userId={}, keyword={}, 条数={}", uid, keyword, arr.length());
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("查询历史记录异常", e);
            return fail(result, UserFacingError.of(e, "查询失败，请稍后重试"));
        }
    }

    /**
     * 删除自己的一条沟通记录（板块三 · 删除记录）。
     * 记录归属取自会话，且仍会校验记录确属当前用户，双重防止越权删除他人数据。
     */
    @DeleteMapping(value = "/record/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> deleteRecord(@PathVariable("id") Long id, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) {
            return fail(result, "尚未登录，请先登录");
        }
        try {
            CommunicationRecord record = recordMapper.selectById(id);
            if (record == null || !uid.equals(record.getUserId())) {
                return fail(result, "记录不存在");
            }
            recordMapper.deleteById(id);
            log.info("删除沟通记录, userId={}, recordId={}", uid, id);
            logService.record(LogService.ACTOR_USER, uid, null, "DELETE_RECORD", "用户删除记录 recordId=" + id);

            result.put("code", 0);
            result.put("msg", "success");
            result.put("data", JSONObject.NULL);
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("删除沟通记录异常", e);
            return fail(result, UserFacingError.of(e, "删除失败，请稍后重试"));
        }
    }

    /**
     * F2 一键确认闭环：记录「对方对本次要点的当面确认结果」。
     *
     * 场景依据：药店、窗口办事时，听障用户把要点给对方看，
     * 对方点头/摇头/只同意一部分——这个结论过去只停在当场，
     * 事后复盘时无从查证「上次到底确认了没有」。这里把它落库。
     *
     * @param id      沟通记录 ID
     * @param body    {result: YES|NO|PARTIAL}
     * @param session 当前会话，记录归属由此确定（不信任前端传的 userId）
     * @return 成功 {code:0, data:{id, confirmResult, confirmedAt}}
     */
    @PostMapping(value = "/record/{id}/confirm", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> confirmRecord(@PathVariable("id") Long id,
                                                    @RequestBody(required = false) Map<String, Object> body,
                                                    HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) {
            return fail(result, "尚未登录，请先登录");
        }
        Object raw = body == null ? null : body.get("result");
        String confirm = raw == null ? "" : String.valueOf(raw).trim().toUpperCase();
        // 只接受三个约定值：前端按钮固定，非法值一律拒绝，避免脏数据进库
        if (!"YES".equals(confirm) && !"NO".equals(confirm) && !"PARTIAL".equals(confirm)) {
            return fail(result, "确认结果只能是 YES / NO / PARTIAL");
        }
        try {
            CommunicationRecord record = recordMapper.selectById(id);
            if (record == null || !uid.equals(record.getUserId())) {
                return fail(result, "记录不存在");
            }
            // 覆盖式更新：对方改主意了（先说「否」后来「是」）应当以最后一次为准
            record.setConfirmResult(confirm);
            record.setConfirmedAt(LocalDateTime.now());
            recordMapper.updateById(record);

            log.info("记录确认结果, userId={}, recordId={}, confirm={}", uid, id, confirm);
            logService.record(LogService.ACTOR_USER, uid, null, "CONFIRM_RECORD",
                    "确认要点 recordId=" + id + " result=" + confirm);

            JSONObject data = new JSONObject();
            data.put("id", id);
            data.put("confirmResult", record.getConfirmResult());
            data.put("confirmedAt", record.getConfirmedAt().toString());
            result.put("code", 0);
            result.put("msg", "success");
            result.put("data", data);
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("记录确认结果异常", e);
            return fail(result, UserFacingError.of(e, "确认失败，请稍后重试"));
        }
    }

    /**
     * 读取会话中的当前用户ID。
     * 会话不存在、未登录、或账号已被停用（管理员停用后应立即失去访问权）时返回 null。
     */
    private Long currentUserId(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object uid = session.getAttribute(SESSION_USER_ID);
        if (!(uid instanceof Long id)) {
            return null;
        }
        User user = userService.getById(id);
        if (user == null || (user.getEnabled() != null && user.getEnabled() == 0)) {
            return null;
        }
        return id;
    }

    /**
     * 从摘要 JSON 里取出降级原因（没有就返回简短说明）。
     *
     * 降级摘要的 _degraded_reason 字段由 LLMService 写入，
     * 这里只取它、不取摘要正文，避免敏感内容进日志表。
     */
    private String extractDegradedReason(String summaryJson) {
        try {
            JSONObject o = new JSONObject(summaryJson);
            String reason = o.optString("_degraded_reason", "");
            return reason.isBlank() ? "未标注原因" : reason;
        } catch (Exception e) {
            return "未标注原因";
        }
    }

    /**
     * 统一封装失败返回：{code:1, msg, data:null}。
     */
    private ResponseEntity<JSONObject> fail(JSONObject result, String msg) {
        result.put("code", 1);
        result.put("msg", msg);
        result.put("data", JSONObject.NULL);
        return ResponseEntity.ok(result);
    }
}