package org.example.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.Conversation;
import org.example.entity.CommunicationRecord;
import org.example.entity.EmergencyCard;
import org.example.entity.UserTerm;
import org.example.entity.User;
import org.example.mapper.CommunicationRecordMapper;
import org.example.mapper.ConversationMapper;
import org.example.mapper.EmergencyCardMapper;
import org.example.mapper.UserTermMapper;
import org.example.service.ConversationService;
import org.example.service.ConfirmTokenService;
import org.example.service.LLMService;
import org.example.service.LogService;
import org.example.service.SuggestService;
import org.example.service.TTSService;
import org.example.service.TermCorrectionService;
import org.example.service.UserService;
import org.example.support.UserFacingError;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 扩展功能控制器：M1 会话 / M2 词库 / M3 原文二次查看 / M6 TTS。
 *
 * 所有接口沿用项目统一返回结构 {code:0成功/1失败, msg, data}。
 * 身份一律取自 HttpSession（键 userId），不接受前端传入的用户标识。
 */
@Slf4j
@RestController
@RequestMapping("/api/ext")
@RequiredArgsConstructor
public class ExtensionController {

    private static final String SESSION_USER_ID = "userId";

    private final ConversationService conversationService;
    private final ConversationMapper conversationMapper;
    private final CommunicationRecordMapper recordMapper;
    private final UserTermMapper termMapper;
    private final TermCorrectionService termCorrectionService;
    private final TTSService ttsService;
    private final LogService logService;
    private final UserService userService;
    private final LLMService llmService;
    private final ConfirmTokenService confirmTokenService;
    private final SuggestService suggestService;
    private final EmergencyCardMapper emergencyCardMapper;

    // ==================== M1 会话 ====================

    /** 取得或新建当前用户的进行中会话 */
    @GetMapping(value = "/conversation/current", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> currentConversation(@RequestParam(value = "scene", required = false) String scene,
                                                          HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        try {
            Conversation conv = conversationService.getOrCreateOpen(uid, scene);
            return ok(result, toConversation(conv));
        } catch (Exception e) {
            log.error("获取当前会话异常", e);
            return fail(result, UserFacingError.of(e, "获取会话失败，请稍后重试"));
        }
    }

    /** 查询当前用户的会话列表 */
    @GetMapping(value = "/conversation/list", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> listConversations(HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        JSONArray arr = new JSONArray();
        for (Conversation c : conversationService.listByUser(uid)) arr.put(toConversation(c));
        return ok(result, arr);
    }

    /**
     * 查询某次会话的沟通记录（按时间正序）。
     *
     * 支持增量拉取：带 afterId 时只返回 id 更大的新记录。
     * 前端「沟通回放」面板每轮录音后刷新一次，全量重取在长会话里不划算。
     */
    @GetMapping(value = "/conversation/{id}/records", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> conversationRecords(@PathVariable("id") Long id,
                                                         @RequestParam(value = "afterId", required = false) Long afterId,
                                                         HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        Conversation conv = conversationService.getById(id);
        if (conv == null || !uid.equals(conv.getUserId())) return fail(result, "会话不存在");
        List<CommunicationRecord> records = conversationService.listRecords(id, afterId);
        JSONArray arr = new JSONArray();
        for (CommunicationRecord r : records) {
            JSONObject o = new JSONObject();
            o.put("id", r.getId());
            o.put("transcript", r.getTranscript());
            o.put("summaryJson", UserFacingError.sanitizePayload(r.getSummaryJson()));
            o.put("language", r.getLanguage() == null ? "MANDARIN" : r.getLanguage());
            o.put("correctionsJson", r.getCorrectionsJson() == null ? "[]" : r.getCorrectionsJson());
            o.put("hasRaw", r.getRawText() != null && !r.getRawText().isEmpty());
            o.put("createdAt", r.getCreatedAt() == null ? "" : r.getCreatedAt().toString());
            // F2：回放面板也要能显示「对方已确认」
            o.put("confirmResult", r.getConfirmResult() == null ? "" : r.getConfirmResult());
            arr.put(o);
        }
        return ok(result, arr);
    }

    /** 结束会话并生成会话级三段式摘要 */
    @PostMapping(value = "/conversation/{id}/close", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> closeConversation(@PathVariable("id") Long id, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String summary = conversationService.closeConversation(uid, id);
        if (summary == null) return fail(result, "会话不存在");
        JSONObject data = new JSONObject();
        data.put("conversationId", id);
        data.put("summaryJson", UserFacingError.sanitizePayload(summary));
        logService.record(LogService.ACTOR_USER, uid, null, "CLOSE_CONVERSATION", "结束会话 conversationId=" + id);
        return ok(result, data);
    }

    /**
     * 沟通教练建议（差异化核心能力）。
     *
     * 与「结束会话」互补：结束会话回答「刚才聊了什么」，
     * 教练回答「接下来该问什么、哪些关键事项还没落实、哪些数字要再核一遍」。
     * 用户不必为了拿建议而提前结束会话，随时可以就当前会话追问一次。
     *
     * body: {conversationId, scene}
     */
    @PostMapping(value = "/coach", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> coach(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        Long conversationId = toLong(body.get("conversationId"));
        if (conversationId == null) return fail(result, "缺少会话标识");
        String scene = str(body.get("scene"));
        try {
            String coachJson = conversationService.coach(uid, conversationId, scene);
            if (coachJson == null) return fail(result, "会话不存在");
            JSONObject data = new JSONObject();
            data.put("conversationId", conversationId);
            data.put("coachJson", UserFacingError.sanitizePayload(coachJson));
            logService.record(LogService.ACTOR_USER, uid, null, "COACH", "生成沟通教练建议 conversationId=" + conversationId);
            return ok(result, data);
        } catch (Exception e) {
            log.error("生成沟通教练建议异常", e);
            return fail(result, UserFacingError.of(e, "生成建议失败，请稍后重试"));
        }
    }

    // ==================== P0 创新：电话沟通护航 ====================

    /**
     * 电话沟通护航（循证调研 P0-2，证据：AAR×华为 2022 调研中 58% 听障用户把
     * 「接打电话」列为最难独立完成事项之首）。
     *
     * 浏览器无权采集蜂窝通话音频，本接口不做实时通话字幕，只做两个 Web 可实现环节：
     *   stage=prep    拨打前：生成开场说明 / 语音菜单预判 / 必问问题 / 必记字段 / 文字渠道请求语；
     *   stage=extract 挂机后：把粘贴的笔记、短信或免提转写片段整理为结构化工单与跟进文本。
     * 模型不可用时 LLMService 内部返回带 _degraded 的规则结果，接口仍返回 code=0。
     *
     * body: {stage:'prep'|'extract', goal?, context?, notes?}
     * @return data: {stage, resultJson}
     */
    @PostMapping(value = "/call-escort", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> callEscort(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String stage = str(body.get("stage")).trim().toLowerCase();
        boolean extract = "extract".equals(stage);
        if (!extract && !"prep".equals(stage)) stage = "prep";

        String input;
        String context = "";
        if (extract) {
            input = str(body.get("notes")).trim();
            if (input.isEmpty()) return fail(result, "请先粘贴通话笔记、短信或转写内容");
            if (input.length() > 4000) input = input.substring(0, 4000);
        } else {
            input = str(body.get("goal")).trim();
            if (input.isEmpty()) return fail(result, "请先填写这通电话要办什么事");
            if (input.length() > 800) input = input.substring(0, 800);
            context = str(body.get("context")).trim();
            if (context.length() > 600) context = context.substring(0, 600);
        }
        try {
            String resultJson = llmService.callEscort(stage, input, context);
            JSONObject data = new JSONObject();
            data.put("stage", stage);
            // 与 coach 接口一致：JSON 以字符串透传并经过敏感字段清洗，由前端解析渲染
            data.put("resultJson", UserFacingError.sanitizePayload(resultJson));
            logService.record(LogService.ACTOR_USER, uid, null,
                    extract ? "CALL_ESCORT_EXTRACT" : "CALL_ESCORT_PREP",
                    extract ? "电话护航·挂机后整理" : "电话护航·拨打前预演");
            return ok(result, data);
        } catch (Exception e) {
            log.error("电话沟通护航异常", e);
            return fail(result, UserFacingError.of(e, "生成失败，请稍后重试或使用内置模板"));
        }
    }

    // ==================== F7 课堂学习护航 ====================

    /**
     * 课堂学习护航：把课堂/讲座/网课转写或粘贴笔记结构化为可复习资产。
     *
     * body: {text, title?}
     * 返回 data.resultJson（与 call-escort 一致，JSON 字符串透传并经敏感字段清洗），
     * 内含 title/summary/outline/keyPoints/assignments/questions/reviewCards/askTeacher/_degraded。
     * 模型不可用时 LLMService 直接返回规则降级结果，HTTP 仍为 code=0，由前端展示降级提示。
     */
    @PostMapping(value = "/study-notes", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> studyNotes(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String text = str(body.get("text")).trim();
        if (text.length() < 20) return fail(result, "课堂内容太短，请至少粘贴 20 个字的转写或笔记");
        if (text.length() > 12000) text = text.substring(0, 12000);
        String title = str(body.get("title")).trim();
        if (title.length() > 80) title = title.substring(0, 80);
        try {
            String resultJson = llmService.studyNotes(text, title);
            JSONObject data = new JSONObject();
            data.put("resultJson", UserFacingError.sanitizePayload(resultJson));
            logService.record(LogService.ACTOR_USER, uid, null,
                    "STUDY_NOTES_GENERATE", "课堂学习护航·结构化笔记");
            return ok(result, data);
        } catch (Exception e) {
            log.error("课堂学习护航异常", e);
            return fail(result, UserFacingError.of(e, "学习笔记生成失败，请稍后重试或先使用原文转写"));
        }
    }

    /**
     * 课堂学习护航二期：就当前课堂原文追问，答案只依据原文并带可核验引用句。
     *
     * body: {text, question}
     * 返回 data.resultJson：{answer, quotes[], _degraded, _degradedReason?}
     */
    @PostMapping(value = "/study-ask", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> studyAsk(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String text = str(body.get("text")).trim();
        if (text.length() < 20) return fail(result, "课堂原文太短，无法基于它回答问题");
        if (text.length() > 12000) text = text.substring(0, 12000);
        String question = str(body.get("question")).trim();
        if (question.length() < 2) return fail(result, "请先输入你想弄清的问题");
        if (question.length() > 200) question = question.substring(0, 200);
        try {
            String resultJson = llmService.studyAsk(text, question);
            JSONObject data = new JSONObject();
            data.put("resultJson", UserFacingError.sanitizePayload(resultJson));
            logService.record(LogService.ACTOR_USER, uid, null,
                    "STUDY_ASK", "课堂学习护航·本课追问");
            return ok(result, data);
        } catch (Exception e) {
            log.error("课堂本课追问异常", e);
            return fail(result, UserFacingError.of(e, "提问失败，请稍后重试，或先把问题记在笔记里"));
        }
    }

    /**
     * V4.5 拍照读药 / 读单据：前端把图片压缩成 data URL 上传，视觉模型结构化解读。
     *
     * body: {image:"data:image/jpeg;base64,..." 或纯 base64, kind?:"medicine|receipt|document", hint?}
     * 返回 data.resultJson：{kind,title,summary,items[{label,value}],warnings[],_degraded?}
     * 模型不可用时 resultJson 内带 _degraded=true 与可读提示，HTTP 仍为 code=0，前端展示重试。
     */
    @PostMapping(value = "/vision-read", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> visionRead(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String image = str(body.get("image")).trim();
        if (image.isEmpty()) return fail(result, "请先拍照或选择图片");
        if (image.length() > 8_000_000) return fail(result, "图片太大，请重新拍摄或压缩后再试");
        if (!image.startsWith("data:image/")) {
            // 兼容只传 base64 正文的调用方：去掉空白后补 JPEG data URL 前缀
            String compact = image.replaceAll("\\s", "");
            if (compact.length() < 100) return fail(result, "图片数据无效，请重新选择图片");
            image = "data:image/jpeg;base64," + compact;
        }
        String kind = str(body.get("kind")).trim();
        String hint = str(body.get("hint")).trim();
        if (hint.length() > 200) hint = hint.substring(0, 200);
        try {
            String resultJson = llmService.visionRead(image, kind, hint);
            JSONObject data = new JSONObject();
            data.put("resultJson", UserFacingError.sanitizePayload(resultJson));
            logService.record(LogService.ACTOR_USER, uid, null,
                    "VISION_READ", "拍照读药/读单据·" + (kind.isBlank() ? "medicine" : kind));
            return ok(result, data);
        } catch (Exception e) {
            log.error("拍照读图异常", e);
            return fail(result, UserFacingError.of(e, "识别失败，请重试或换一张更清晰的照片"));
        }
    }

    /**
     * V4.5 面对面翻译：外语 ↔ 中文，结果可由前端直接朗读给对方听。
     *
     * body: {text, source?:"auto|zh|en|ja|ko|fr|es|de|ru", target?:"zh|en|..."}
     * 返回 data.resultJson：{original,translated,sourceLang,targetLang,_degraded?}
     */
    @PostMapping(value = "/translate", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> translate(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String text = str(body.get("text")).trim();
        if (text.isEmpty()) return fail(result, "请输入或粘贴要翻译的文字");
        if (text.length() > 2000) text = text.substring(0, 2000);
        String source = str(body.get("source")).trim();
        String target = str(body.get("target")).trim();
        try {
            String resultJson = llmService.translate(text, source, target);
            JSONObject data = new JSONObject();
            data.put("resultJson", UserFacingError.sanitizePayload(resultJson));
            logService.record(LogService.ACTOR_USER, uid, null,
                    "TRANSLATE", "面对面翻译·" + (source.isBlank() ? "auto" : source) + "->"
                            + (target.isBlank() ? "zh" : target));
            return ok(result, data);
        } catch (Exception e) {
            log.error("面对面翻译异常", e);
            return fail(result, UserFacingError.of(e, "翻译失败，请稍后重试，或直接把文字展示给对方"));
        }
    }

    // ==================== F1 表达预测 ====================

    /**
     * 表达预测：根据输入框已有文字、场景与当前会话上文，给出「接下来可能要说什么」。
     *
     * 前端会先用本地句式立刻出候选（不依赖网络），这个接口只负责补充
     * 上文候选与模型候选。模型 6.5 秒硬超时，失败时返回本地候选并标 degraded，
     * 输入体验不会因为上游不可用而中断。
     *
     * body: {text, scene, conversationId}
     */
    @PostMapping(value = "/suggest", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> suggest(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String text = str(body.get("text")).trim();
        if (text.isEmpty()) return fail(result, "请输入要说的内容");
        // 长度设上限：候选是按输入缓存的，超长文本会让缓存键失去意义
        if (text.length() > 200) text = text.substring(0, 200);
        JSONObject data = new JSONObject();
        try {
            SuggestService.Result r = suggestService.suggest(uid, text,
                    str(body.get("scene")), toLong(body.get("conversationId")));
            data.put("candidates", r.candidates());
            data.put("degraded", r.degraded());
            return ok(result, data);
        } catch (Exception e) {
            log.error("生成表达预测异常", e);
            return fail(result, UserFacingError.of(e, "预测失败，请直接输入或点常用语"));
        }
    }

    /**
     * 记录表达预测的采用/忽略，用于个性化排序。
     *
     * body: {text, candidate, action: adopt|ignore, scene}
     * 只写日志，不返回业务数据；前端不等待结果，失败也不打扰用户。
     */
    @PostMapping(value = "/suggest/feedback", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> suggestFeedback(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String action = str(body.get("action")).trim().toLowerCase();
        if (!List.of("adopt", "ignore").contains(action)) return fail(result, "未知的反馈动作");
        String candidate = str(body.get("candidate")).trim();
        // 采用必须有具体候选句；忽略可以只记触发它的输入
        if ("adopt".equals(action) && candidate.isEmpty()) return fail(result, "缺少候选内容");
        suggestService.feedback(uid, str(body.get("text")), candidate, action, str(body.get("scene")));
        return ok(result, null);
    }

    // ==================== F3 紧急沟通卡 ====================

    /**
     * 读取当前用户的紧急沟通卡。
     *
     * 返回 contentJson 字符串（空卡片返回 "{}"），前端解析后渲染；
     * 不在这里拆字段，避免不同用户需要的条目差异被接口写死。
     */
    @GetMapping(value = "/emergency-card", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> getEmergencyCard(HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        EmergencyCard card = emergencyCardMapper.selectOne(
                new LambdaQueryWrapper<EmergencyCard>().eq(EmergencyCard::getUserId, uid));
        JSONObject data = new JSONObject();
        data.put("contentJson", card == null || card.getContentJson() == null ? "{}" : card.getContentJson());
        data.put("updatedAt", card == null || card.getUpdatedAt() == null ? "" : card.getUpdatedAt().toString());
        return ok(result, data);
    }

    /**
     * 保存紧急沟通卡（按用户 upsert）。
     *
     * body: {contentJson}
     * 前端会先写 localStorage 再调这里，所以本接口失败不影响离线可用，
     * 只是「换设备同步」会晚一点。
     */
    @PostMapping(value = "/emergency-card", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> saveEmergencyCard(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String content = str(body.get("contentJson")).trim();
        if (content.isEmpty()) return fail(result, "卡片内容不能为空");
        // 上限 8KB：紧急卡是几张短条目，超长内容既存不下也没人看得完
        if (content.length() > 8000) return fail(result, "卡片内容过长，请精简后再保存");
        EmergencyCard exists = emergencyCardMapper.selectOne(
                new LambdaQueryWrapper<EmergencyCard>().eq(EmergencyCard::getUserId, uid));
        if (exists == null) {
            EmergencyCard card = new EmergencyCard();
            card.setUserId(uid);
            card.setContentJson(content);
            card.setUpdatedAt(LocalDateTime.now());
            emergencyCardMapper.insert(card);
        } else {
            exists.setContentJson(content);
            exists.setUpdatedAt(LocalDateTime.now());
            emergencyCardMapper.updateById(exists);
        }
        logService.record(LogService.ACTOR_USER, uid, null, "SAVE_EMERGENCY_CARD", "更新紧急沟通卡");
        return ok(result, null);
    }

    // ==================== M2 词库 ====================

    /** 查询当前用户词库 */
    @GetMapping(value = "/terms", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> listTerms(HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        List<UserTerm> terms = termMapper.selectList(
                new LambdaQueryWrapper<UserTerm>().eq(UserTerm::getUserId, uid).orderByDesc(UserTerm::getHitCount));
        JSONArray arr = new JSONArray();
        for (UserTerm t : terms) arr.put(toTerm(t));
        return ok(result, arr);
    }

    /** 新增词条：body {term, aliases:[], category} */
    @PostMapping(value = "/terms", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> addTerm(@RequestBody Map<String, Object> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        String term = str(body.get("term")).trim();
        if (term.isEmpty()) return fail(result, "请填写正确写法");
        // 长度校验必须与库表 user_term.term varchar(100) 对齐，
        // 否则超长会由 MySQL 抛 DataTooLong，最终返回 500 错误页而非统一响应
        if (term.length() > 100) return fail(result, "正确写法不能超过 100 个字符");
        String category = str(body.get("category")).toUpperCase();
        if (!List.of("MEDICINE", "PERSON", "PLACE", "ORG", "OTHER").contains(category)) category = "OTHER";
        Object aliasesObj = body.get("aliases");
        JSONArray aliases = aliasesObj instanceof List<?> list ? new JSONArray(list)
                : (aliasesObj instanceof String s && !s.isBlank() ? new JSONArray(s) : new JSONArray());
        // 别名条数与单条长度都要设上限：纠错是每轮语音的必经链路，
        // 无限制的别名会让匹配成本随用户输入线性膨胀
        if (aliases.length() > 20) return fail(result, "易混淆写法最多 20 条");
        for (int i = 0; i < aliases.length(); i++) {
            if (String.valueOf(aliases.get(i)).trim().length() > 50) {
                return fail(result, "单条易混淆写法不能超过 50 个字符");
            }
        }

        UserTerm exists = termMapper.selectOne(new LambdaQueryWrapper<UserTerm>()
                .eq(UserTerm::getUserId, uid).eq(UserTerm::getTerm, term));
        if (exists != null) return fail(result, "该词条已存在");

        UserTerm t = new UserTerm();
        t.setUserId(uid);
        t.setTerm(term);
        t.setAliases(aliases.toString());
        t.setCategory(category);
        t.setHitCount(0);
        t.setCreatedAt(LocalDateTime.now());
        termMapper.insert(t);
        logService.record(LogService.ACTOR_USER, uid, null, "ADD_TERM", "新增词条 " + term);
        return ok(result, toTerm(t));
    }

    /** 删除词条 */
    @DeleteMapping(value = "/terms/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> deleteTerm(@PathVariable("id") Long id, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        UserTerm t = termMapper.selectById(id);
        if (t == null || !uid.equals(t.getUserId())) return fail(result, "词条不存在");
        termMapper.deleteById(id);
        return ok(result, null);
    }

    // ==================== M3 敏感信息二次查看 ====================

    /**
     * 申请「查看原文」的一次性确认令牌。
     *
     * 为什么多这一步：原先读原文只校验 confirm=true，而那个参数由前端写死，
     * 任何知道接口地址的人都能绕过弹窗直接取原文。
     * 现在改成服务端签发令牌——绑定申请人、记录与用途，两分钟有效，用过即废。
     *
     * @param id 记录 ID
     * @return {token, expiresInMs}
     */
    @PostMapping(value = "/record/{id}/confirm-token", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> issueRawConfirmToken(@PathVariable("id") Long id, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        CommunicationRecord r = recordMapper.selectById(id);
        if (r == null || !uid.equals(r.getUserId())) return fail(result, "记录不存在");
        JSONObject data = new JSONObject();
        data.put("token", confirmTokenService.issue(uid, id, ConfirmTokenService.PURPOSE_RAW));
        data.put("expiresInMs", confirmTokenService.ttlMs());
        return ok(result, data);
    }

    /**
     * 查看原始文本：必须带服务端签发的一次性确认令牌，
     * 且记录归属必须是当前用户。查看行为写入日志（只记记录ID，不记原文）。
     */
    @GetMapping(value = "/record/{id}/raw", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> revealRaw(@PathVariable("id") Long id,
                                                @RequestParam(value = "token", required = false) String token,
                                                HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        CommunicationRecord r = recordMapper.selectById(id);
        if (r == null || !uid.equals(r.getUserId())) return fail(result, "记录不存在");
        if (!confirmTokenService.consume(token, uid, id, ConfirmTokenService.PURPOSE_RAW)) {
            return fail(result, "确认已失效，请重新点击查看原文");
        }
        JSONObject data = new JSONObject();
        data.put("rawText", r.getRawText() == null ? "" : r.getRawText());
        logService.record(LogService.ACTOR_USER, uid, null, "REVEAL_RAW", "二次确认查看原文 recordId=" + id);
        return ok(result, data);
    }

    // ==================== M6 后端 TTS ====================

    /** 合成语音，返回 mp3 二进制流 */
    @PostMapping(value = "/tts", produces = "audio/mpeg")
    public ResponseEntity<byte[]> tts(@RequestBody Map<String, String> body, HttpSession session) {
        Long uid = currentUserId(session);
        if (uid == null) return ResponseEntity.status(401).body(new byte[0]);
        TTSService.TtsResult r = ttsService.synthesize(str(body.get("text")),
                str(body.get("voice")), str(body.get("speed")));
        if (!r.success()) {
            log.warn("TTS 失败, userId={}, reason={}", uid, r.error());
            return ResponseEntity.status(502).body(new byte[0]);
        }
        return ResponseEntity.ok()
                .header("Content-Type", "audio/mpeg")
                .header("X-TTS-Cache", String.valueOf(r.fromCache()))
                .body(r.audio());
    }

    // ==================== 大模型可用性自检 ====================

    /**
     * 「使用声明」需要的第三方与模型信息。
     *
     * 界面上的使用声明是对用户的承诺：说文字发给了哪个模型，
     * 就得真的是那个模型。所以这里不写死文案，而是把当前真实配置取出来，
     * 让声明等于事实（详见 LLMService.disclosureModels）。
     *
     * 只包含供应商名与模型标识，不含可用性、错误码、熔断时间等运维信息——
     * 那些留在 /llm/health 里给后台管理台用。
     *
     * 不要求登录：使用声明在登录之前就要展示。
     */
    @GetMapping(value = "/disclosure", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> disclosure() {
        JSONObject result = new JSONObject();
        JSONObject data = new JSONObject();
        data.put("speechProvider", "百度智能云");
        java.util.LinkedHashSet<String> providerNames = new java.util.LinkedHashSet<>();
        JSONArray models = new JSONArray();
        for (LLMService.DisclosureModel dm : llmService.disclosureModels()) {
            providerNames.add(dm.provider());
            JSONObject m = new JSONObject();
            m.put("provider", dm.provider());
            m.put("model", dm.model());
            m.put("primary", dm.primary());
            models.put(m);
        }
        data.put("llmProviders", new JSONArray(providerNames));
        data.put("models", models);
        return ok(result, data);
    }

    /**
     * 查询大模型服务可用性。
     *
     * 大模型是外部依赖：账号未开通模型、额度耗尽、Key 失效等问题，
     * 在旧实现里只表现为「摘要字段是空的」，用户完全无从判断原因。
     * 这里把状态显式暴露，前端据此显示明确提示，
     * 把「静默降级」变成「可见的降级」，同时给出可执行的排查线索。
     *
     * @param force 是否强制重新探测（默认走 5 分钟缓存）
     * @return {available, model, provider, reason, errorCode}
     */
    @GetMapping(value = "/llm/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> llmHealth(HttpSession session,
                                               @RequestParam(value = "force", defaultValue = "false") boolean force) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        LLMService.HealthStatus h = llmService.checkHealth(force);
        JSONObject data = new JSONObject();
        data.put("available", h.available());
        data.put("model", h.model());
        data.put("provider", h.provider());
        data.put("reason", h.reason());
        data.put("errorCode", h.errorCode() == null ? JSONObject.NULL : h.errorCode());
        // 候选链：运维据此知道「开通哪个模型就能恢复」，不必逐个试
        data.put("candidates", new JSONArray(h.candidates()));
        // 熔断剩余毫秒：0 表示未熔断。静默的熔断和静默的故障在日志里长得一样，
        // 把它显式化才能回答「为什么这次没调模型」
        data.put("circuitRemainingMs", h.circuitRemainingMs());
        return ok(result, data);
    }

    /**
     * 列出账号可见的模型并逐个实测可用性，直接给出可用的模型名。
     *
     * 2026-12-07 实测发现：配置里的 ernie-4.5-turbo-32k 早已下线，返回 invalid_model；
     * 而账号实际可用的是 ernie-5.5-flash-preview 等新模型。这个接口把
     * 「列清单 + 逐个实测」自动化，避免人工猜模型名反复试错。
     *
     * @param maxProbe 最多实测多少个模型（默认 12，控制耗时）
     * @return {provider, listed, probes[], recommended, recommendedNote, accountLevelError}
     */
    @GetMapping(value = "/llm/models", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> llmModels(HttpSession session,
                                                @RequestParam(value = "maxProbe", defaultValue = "12") int maxProbe) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        int limit = Math.max(1, Math.min(maxProbe, 30));
        LLMService.ModelInventory inv = llmService.inspectModels(limit);
        JSONObject data = new JSONObject();
        data.put("provider", inv.provider());
        data.put("listed", inv.listed());
        // recommended 必须是可直接复制进配置的纯模型名，说明文字另放 recommendedNote
        data.put("recommended", inv.recommended() == null ? JSONObject.NULL : inv.recommended());
        data.put("recommendedNote", inv.recommendedNote() == null ? JSONObject.NULL : inv.recommendedNote());
        data.put("accountLevelError", inv.accountLevelError() == null ? JSONObject.NULL : inv.accountLevelError());
        JSONArray probes = new JSONArray();
        for (LLMService.ModelProbe p : inv.probes()) {
            JSONObject o = new JSONObject();
            o.put("model", p.model());
            o.put("usable", p.usable());
            o.put("latencyMs", p.latencyMs());
            o.put("note", p.note());
            probes.put(o);
        }
        data.put("probes", probes);
        return ok(result, data);
    }

    // ==================== 内部工具 ====================

    /**
     * F4 沟通结果分享卡：把「这次谈了什么、确认了什么、还差什么」压成一段纯文本。
     *
     * 为什么由后端出文本、由前端 canvas 出图：
     *   文本要复用会话摘要（模型不可用时用规则拼接兜底），这层数据在后端；
     *   出图是纯展示，放前端可以做到「不上传、不新增依赖、离线也能存图」。
     *
     * @return {code:0, data:{conversationId, text}}
     */
    @GetMapping(value = "/conversation/{id}/share-card", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> shareCard(@PathVariable("id") Long id, HttpSession session) {
        JSONObject result = new JSONObject();
        Long uid = currentUserId(session);
        if (uid == null) return fail(result, "尚未登录，请先登录");
        Conversation conv = conversationService.getById(id);
        if (conv == null || !uid.equals(conv.getUserId())) return fail(result, "会话不存在");
        List<CommunicationRecord> records = conversationService.listRecords(id, null);

        JSONObject data = new JSONObject();
        data.put("conversationId", id);
        data.put("text", buildShareText(conv, records));
        return ok(result, data);
    }

    /**
     * 拼分享卡正文。
     *
     * 优先用会话级三段式摘要（process/conclusions/pending）；
     * 会话还没结束时摘要为空，或摘要处于降级状态时，
     * 退回到各轮要点里的 key_request / todos 规则拼接——
     * 分享卡是「发给家人看」的，宁可用粗糙的规则结果，也不能给一张空卡。
     */
    private String buildShareText(Conversation conv, List<CommunicationRecord> records) {
        StringBuilder sb = new StringBuilder();
        sb.append("【沟通要点分享】\n");
        String when = conv.getStartedAt() == null ? "" : conv.getStartedAt().toString().replace('T', ' ');
        if (when.length() > 16) when = when.substring(0, 16);
        sb.append("时间：").append(when.isEmpty() ? "—" : when);
        sb.append("　场景：").append(sceneLabel(conv.getScene()));
        sb.append("\n轮次：").append(conv.getTurnCount() == null ? 0 : conv.getTurnCount()).append(" 轮\n");

        boolean filled = false;
        String summary = conv.getSummary();
        if (summary != null && !summary.isBlank()) {
            try {
                JSONObject s = new JSONObject(summary);
                // 降级摘要（_degraded）里只有一句「暂不可用」，直接用它会让分享卡
                // 变成一张空话卡；宁可不写这一段，交给下面的规则兜底。
                if (!s.optBoolean("_empty", false) && !s.optBoolean("_degraded", false)) {
                    String process = s.optString("process", "");
                    if (!process.isBlank()) {
                        sb.append("\n■ 沟通经过\n").append(process).append("\n");
                    }
                    JSONArray conclusions = s.optJSONArray("conclusions");
                    if (conclusions != null && conclusions.length() > 0) {
                        sb.append("\n■ 达成的结论\n");
                        for (int i = 0; i < conclusions.length(); i++) {
                            sb.append("· ").append(conclusions.optString(i)).append("\n");
                        }
                    }
                    JSONArray pending = s.optJSONArray("pending");
                    if (pending != null && pending.length() > 0) {
                        sb.append("\n■ 还需要办的事\n");
                        for (int i = 0; i < pending.length(); i++) {
                            sb.append("· ").append(pending.optString(i)).append("\n");
                        }
                    }
                    filled = !process.isBlank()
                            || (conclusions != null && conclusions.length() > 0)
                            || (pending != null && pending.length() > 0);
                }
            } catch (Exception ignored) {
                // 摘要格式异常时直接走下面的规则兜底
            }
        }

        if (!filled) {
            StringBuilder requests = new StringBuilder();
            StringBuilder todos = new StringBuilder();
            for (CommunicationRecord r : records) {
                if (r.getSummaryJson() == null || r.getSummaryJson().isBlank()) continue;
                try {
                    JSONObject s = new JSONObject(r.getSummaryJson());
                    String req = s.optString("key_request", "");
                    if (!req.isBlank()) requests.append("· ").append(req).append("\n");
                    JSONArray t = s.optJSONArray("todos");
                    if (t != null) {
                        for (int i = 0; i < t.length(); i++) {
                            String item = t.optString(i, "");
                            if (!item.isBlank()) todos.append("· ").append(item).append("\n");
                        }
                    }
                } catch (Exception ignored) {
                    // 单轮摘要异常不影响整张卡
                }
            }
            if (requests.length() > 0) sb.append("\n■ 对方诉求\n").append(requests);
            if (todos.length() > 0) sb.append("\n■ 需要办的事\n").append(todos);
            // 连要点都没有（模型全程不可用）时，退到最后一层：直接摘几轮原话。
            // 分享卡是拿给家人看的，粗糙的原话也比空白有用。
            if (requests.length() == 0 && todos.length() == 0) {
                StringBuilder lines = new StringBuilder();
                int n = 0;
                for (CommunicationRecord r : records) {
                    String t = r.getTranscript();
                    if (t == null || t.isBlank()) continue;
                    if (n++ >= 4) break;
                    lines.append("· ").append(t.length() > 40 ? t.substring(0, 40) + "…" : t).append("\n");
                }
                if (lines.length() > 0) sb.append("\n■ 沟通记录\n").append(lines);
            }
        }

        sb.append("\n————\n");
        sb.append("本卡由「听障辅助沟通工具」根据语音识别与自动整理生成，")
                .append("可能存在误差，具体以对方当面说明或书面材料为准。\n");
        return sb.toString();
    }

    /** 场景 key → 中文名，分享卡上的场景要能直接读 */
    private String sceneLabel(String scene) {
        if (scene == null) return "日常沟通";
        switch (scene) {
            case "medical": return "医院问诊";
            case "bank": return "银行金融";
            case "shopping": return "药店 / 购物";
            case "delivery": return "快递 / 外卖";
            case "transport": return "交通出行";
            case "government": return "政务窗口";
            default: return "日常沟通";
        }
    }

    private JSONObject toConversation(Conversation c) {
        JSONObject o = new JSONObject();
        o.put("id", c.getId());
        o.put("scene", c.getScene());
        o.put("title", c.getTitle() == null ? "" : c.getTitle());
        o.put("status", c.getStatus());
        o.put("turnCount", c.getTurnCount() == null ? 0 : c.getTurnCount());
        o.put("startedAt", c.getStartedAt() == null ? "" : c.getStartedAt().toString());
        o.put("endedAt", c.getEndedAt() == null ? "" : c.getEndedAt().toString());
        o.put("summary", c.getSummary() == null ? "" : c.getSummary());
        return o;
    }

    private JSONObject toTerm(UserTerm t) {
        JSONObject o = new JSONObject();
        o.put("id", t.getId());
        o.put("term", t.getTerm());
        o.put("aliases", t.getAliases() == null ? "[]" : t.getAliases());
        o.put("category", t.getCategory());
        o.put("hitCount", t.getHitCount() == null ? 0 : t.getHitCount());
        return o;
    }

    private Long currentUserId(HttpSession session) {
        if (session == null) return null;
        Object uid = session.getAttribute(SESSION_USER_ID);
        if (!(uid instanceof Long id)) return null;
        User user = userService.getById(id);
        if (user == null || (user.getEnabled() != null && user.getEnabled() == 0)) return null;
        return id;
    }

    private String str(Object o) { return o == null ? "" : String.valueOf(o); }

    /**
     * 把请求体里的标识字段转成 Long。
     *
     * 前端可能传数字也可能传字符串（JSON 序列化行为不一致），
     * 这里两种都吃下；解析失败返回 null，由调用方给出可读的报错。
     */
    private Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        String s = String.valueOf(o).trim();
        if (s.isEmpty()) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private ResponseEntity<JSONObject> ok(JSONObject result, Object data) {
        result.put("code", 0);
        result.put("msg", "success");
        result.put("data", data == null ? JSONObject.NULL : data);
        return ResponseEntity.ok(result);
    }

    private ResponseEntity<JSONObject> fail(JSONObject result, String msg) {
        result.put("code", 1);
        result.put("msg", msg);
        result.put("data", JSONObject.NULL);
        return ResponseEntity.ok(result);
    }
}
