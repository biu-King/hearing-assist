package org.example.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.Conversation;
import org.example.entity.CommunicationRecord;
import org.example.mapper.ConversationMapper;
import org.example.mapper.CommunicationRecordMapper;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 会话聚合服务（M1）。
 *
 * 把一条条孤立的沟通记录组织为"一次完整的面对面沟通"，是本项目区别于
 * 通用语音转文字工具的核心能力之一——通用工具产出的是散落的转写片段，
 * 而真实沟通是有上下文的连续过程。
 *
 * 会话边界规则：
 *   1. 用户主动点"结束本次沟通"；
 *   2. 同一会话 30 分钟无新记录则惰性判定为关闭（下次访问时结算）。
 * 并发约束：同一用户至多一条 OPEN 会话（数据库唯一索引 + 应用层查询双重保证）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationService {

    /** 会话空闲判定阈值：30 分钟无新记录视为本次沟通结束 */
    public static final int IDLE_MINUTES = 30;

    /** 会话状态 */
    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_CLOSED = "CLOSED";

    /** 支持的场景标识 */
    public static final List<String> SCENES = List.of("medical", "bank", "shopping", "delivery", "transport", "government", "daily");

    private final ConversationMapper conversationMapper;
    private final CommunicationRecordMapper recordMapper;
    private final LLMService llmService;

    /**
     * 取得当前用户的进行中会话；没有则按场景新建。
     * 若存在已超时（30 分钟无新记录）的 OPEN 会话，先惰性关闭再新建。
     *
     * @param userId 当前用户
     * @param scene  场景标识，非法值回落为 daily
     * @return 可用会话
     */
    public Conversation getOrCreateOpen(Long userId, String scene) {
        // 防御 null：List.of() 是不可变集合，contains(null) 会抛 NPE，
        // 而 scene 在多个入口都是可选参数，必须在此归一化。
        String safeScene = (scene == null || !SCENES.contains(scene)) ? "daily" : scene;
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(IDLE_MINUTES);

        List<Conversation> openList = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getStatus, STATUS_OPEN)
                        .orderByDesc(Conversation::getStartedAt));

        Conversation reusable = null;
        for (Conversation c : openList) {
            LocalDateTime lastActive = lastRecordTime(c);
            if (lastActive != null && lastActive.isBefore(threshold)) {
                closeConversation(c);
                log.info("会话超时自动关闭, conversationId={}, lastActive={}", c.getId(), lastActive);
            } else if (reusable == null) {
                reusable = c;
            } else {
                // 防御性处理：异常出现多条 OPEN 时，多余的也关闭
                closeConversation(c);
            }
        }
        // 用户显式切换场景时，旧场景会话应当结束，而不是把新场景的记录挂到旧会话上。
        // 否则界面选了「医疗」，库里的会话仍标成「日常」，按场景聚合的意义就丢了。
        // 仅当 scene 显式传入且合法时才触发，不传 scene 的调用（如历史接口）仍复用现有会话。
        if (reusable != null && scene != null && SCENES.contains(scene)
                && reusable.getScene() != null && !scene.equals(reusable.getScene())) {
            closeConversation(reusable);
            log.info("场景切换，自动结束上一会话, conversationId={}, from={}, to={}",
                    reusable.getId(), reusable.getScene(), scene);
            reusable = null;
        }
        if (reusable != null) return reusable;

        Conversation created = new Conversation();
        created.setUserId(userId);
        created.setScene(safeScene);
        created.setTitle(null);
        created.setStatus(STATUS_OPEN);
        created.setTurnCount(0);
        created.setStartedAt(LocalDateTime.now());
        try {
            conversationMapper.insert(created);
        } catch (Exception e) {
            // 并发下唯一索引冲突：回查已存在的 OPEN 会话
            log.warn("新建会话冲突，回查已有会话, userId={}", userId, e);
            Conversation existing = conversationMapper.selectOne(
                    new LambdaQueryWrapper<Conversation>()
                            .eq(Conversation::getUserId, userId)
                            .eq(Conversation::getStatus, STATUS_OPEN)
                            .orderByDesc(Conversation::getId)
                            .last("LIMIT 1"));
            if (existing != null) return existing;
            throw e;
        }
        return created;
    }

    /** 取会话内最后一条记录时间；无记录时回落到会话开始时间 */
    private LocalDateTime lastRecordTime(Conversation conversation) {
        CommunicationRecord last = recordMapper.selectOne(
                new LambdaQueryWrapper<CommunicationRecord>()
                        .eq(CommunicationRecord::getConversationId, conversation.getId())
                        .orderByDesc(CommunicationRecord::getCreatedAt)
                        .last("LIMIT 1"));
        if (last != null && last.getCreatedAt() != null) return last.getCreatedAt();
        return conversation.getStartedAt();
    }

    /** 记录一轮沟通后更新会话轮次与标题（标题取首轮摘要） */
    public void attachRecord(Conversation conversation, String summaryText) {
        conversation.setTurnCount((conversation.getTurnCount() == null ? 0 : conversation.getTurnCount()) + 1);
        if (conversation.getTitle() == null || conversation.getTitle().isBlank()) {
            String title = summaryText == null ? "" : summaryText.trim();
            if (title.length() > 40) title = title.substring(0, 40) + "…";
            conversation.setTitle(title);
        }
        conversationMapper.updateById(conversation);
    }

    /**
     * 结束会话并生成会话级三段式摘要。
     * 把该会话全部轮次的要点按时间拼接后交给大模型，输出
     * "本次沟通过程 / 达成的结论 / 遗留事项"三段式摘要。
     */
    public String closeConversation(Long userId, Long conversationId) {
        Conversation conv = conversationMapper.selectById(conversationId);
        if (conv == null || !userId.equals(conv.getUserId())) return null;
        // 幂等：已结束的会话直接返回既有摘要，不重复调用大模型，
        // 也不覆盖 endedAt。否则用户连点两次「结束本次沟通」就会多烧一次额度。
        if (STATUS_CLOSED.equals(conv.getStatus())) {
            String existing = conv.getSummary();
            return existing == null || existing.isBlank() ? emptyConversationSummary() : existing;
        }
        return closeConversation(conv);
    }

    private String closeConversation(Conversation conv) {
        List<CommunicationRecord> records = recordMapper.selectList(
                new LambdaQueryWrapper<CommunicationRecord>()
                        .eq(CommunicationRecord::getConversationId, conv.getId())
                        .orderByAsc(CommunicationRecord::getCreatedAt));

        // 空会话（0 轮）没有可摘要的内容，不应发起大模型调用：
        // 一是白白消耗额度，二是降级路径会写入「会话摘要暂不可用」，
        // 让用户误以为自己的沟通内容丢了。空会话直接标记结束即可。
        if (records.isEmpty()) {
            String summary = emptyConversationSummary();
            conv.setSummary(summary);
            conv.setStatus(STATUS_CLOSED);
            conv.setEndedAt(LocalDateTime.now());
            conversationMapper.updateById(conv);
            log.info("空会话关闭，跳过摘要生成, conversationId={}", conv.getId());
            return summary;
        }

        StringBuilder transcript = joinTranscript(records);

        String summary = llmService.summarizeConversation(transcript.toString());
        conv.setSummary(summary);
        conv.setStatus(STATUS_CLOSED);
        conv.setEndedAt(LocalDateTime.now());
        conversationMapper.updateById(conv);
        log.info("会话关闭并生成摘要, conversationId={}, turns={}", conv.getId(), records.size());
        return summary;
    }

    /**
     * 把一个会话的全部轮次拼成一段可供大模型阅读的文本。
     *
     * 摘要与教练共用同一份拼接结果：两者观察的是同一次沟通，
     * 若各自拼接，很容易出现「摘要说清了但教练没看到」这类口径不一致。
     *
     * @param records 按时间升序的沟通记录
     * @return 形如 "第1轮：…\n  诉求：…\n第2轮：…" 的文本
     */
    private StringBuilder joinTranscript(List<CommunicationRecord> records) {
        StringBuilder transcript = new StringBuilder();
        int idx = 1;
        for (CommunicationRecord r : records) {
            transcript.append("第").append(idx++).append("轮：")
                    .append(r.getTranscript() == null ? "" : r.getTranscript()).append("\n");
            if (r.getSummaryJson() != null && !r.getSummaryJson().isBlank()) {
                try {
                    JSONObject s = new JSONObject(r.getSummaryJson());
                    String key = s.optString("key_request", "");
                    if (!key.isBlank()) transcript.append("  诉求：").append(key).append("\n");
                } catch (Exception ignored) {
                    // 摘要格式异常时跳过，不影响会话级摘要
                }
            }
        }
        return transcript;
    }

    /**
     * 沟通教练建议。
     *
     * 与「结束会话」的区别：结束会话产出的是这次沟通讲了什么，
     * 教练产出的是「接下来该问什么、还没落实什么、哪些数字要再核一遍」，
     * 两者互补而不重复。用户不必为了拿建议而提前结束会话。
     *
     * @param userId         当前用户
     * @param conversationId 会话 ID
     * @param scene          当前场景
     * @return 合法 JSON 字符串；会话不存在或无权访问时返回 null
     */
    public String coach(Long userId, Long conversationId, String scene) {
        Conversation conv = conversationMapper.selectById(conversationId);
        if (conv == null || !userId.equals(conv.getUserId())) return null;
        List<CommunicationRecord> records = recordMapper.selectList(
                new LambdaQueryWrapper<CommunicationRecord>()
                        .eq(CommunicationRecord::getConversationId, conv.getId())
                        .orderByAsc(CommunicationRecord::getCreatedAt));
        // 空会话没有可分析的内容，直接返回空结果而不是发起上游调用
        if (records.isEmpty()) {
            log.info("空会话教练请求，跳过上游调用, conversationId={}", conv.getId());
            return llmService.coach("", scene);
        }
        StringBuilder transcript = joinTranscript(records);
        log.info("生成沟通教练建议, conversationId={}, turns={}", conv.getId(), records.size());
        return llmService.coach(transcript.toString(), scene);
    }

    /**
     * 查询会话内的沟通记录（按时间正序），支持增量拉取。
     *
     * afterId 非空时只返回 id 大于它的记录。前端每完成一轮录音就刷新一次
     * 「沟通回放」面板，若每次都全量重取，会话越长请求越重；
     * 而听障用户恰恰是最容易在一个会话里聊很久的人。
     *
     * @param conversationId 会话 ID
     * @param afterId        已有记录的最大 ID；为空表示取全部
     * @return 按时间升序的记录列表
     */
    public List<CommunicationRecord> listRecords(Long conversationId, Long afterId) {
        LambdaQueryWrapper<CommunicationRecord> query = new LambdaQueryWrapper<CommunicationRecord>()
                .eq(CommunicationRecord::getConversationId, conversationId)
                .orderByAsc(CommunicationRecord::getCreatedAt);
        // 防御非正数：0 或负数不是合法游标，按全量处理而不是返回空
        if (afterId != null && afterId > 0) {
            query.gt(CommunicationRecord::getId, afterId);
        }
        return recordMapper.selectList(query);
    }

    /**
     * 空会话的占位摘要。
     *
     * 结构与正常的三段式摘要保持一致（process/conclusions/pending），
     * 这样前端渲染摘要卡片时不需要判断会话是否为空，
     * 额外用 _empty 标记区分「本来就没内容」和「降级失败」。
     */
    private String emptyConversationSummary() {
        JSONObject o = new JSONObject();
        o.put("process", "本次会话没有产生沟通内容。");
        o.put("conclusions", new JSONArray());
        o.put("pending", new JSONArray());
        o.put("_empty", true);
        return o.toString();
    }

    /** 查询用户会话列表（含进行中与已结束） */
    public List<Conversation> listByUser(Long userId) {
        return conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .orderByDesc(Conversation::getStartedAt));
    }

    /** 查询会话详情（鉴权由调用方保证） */
    public Conversation getById(Long conversationId) {
        return conversationMapper.selectById(conversationId);
    }
}
