package org.example.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.CommunicationRecord;
import org.example.entity.Conversation;
import org.example.mapper.CommunicationRecordMapper;
import org.example.mapper.ConversationMapper;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 表达预测（F1）服务端部分。
 *
 * 听障用户的第一痛点是「说不出来」：转写解决了听懂，但轮到自己说话时
 * 仍然要在几秒内组织出一句完整、得体的话。这里做两件事：
 *
 * 1. 上文候选（L2）：从当前会话最近几轮记录里取出「核心诉求」，
 *    拼成可直接说出口的确认句——内容全部来自真实记录，零编造风险。
 * 2. 模型候选（L3）：带上场景与上文调用大模型，硬超时 3 秒，
 *    超时/失败一律静默降级，绝不让输入框等模型。
 *
 * 结果按「场景 + 输入」缓存 5 分钟：同一个词被反复打出时不重复消耗额度，
 * 这也是本项目「最大限度节省 token」的硬要求。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SuggestService {

    /** 候选缓存有效期：5 分钟，与任务书约定一致 */
    private static final long CACHE_TTL_MS = 5 * 60 * 1000L;
    /** 缓存条数上限，超过直接清空（内存远比重复调模型便宜） */
    private static final int CACHE_MAX = 500;
    /** 模型层硬超时，超过就降级 */
    private static final long MODEL_TIMEOUT_MS = 3000L;

    /** 场景 key → 中文标签，提示词里不出现英文 key，模型才不会把场景当变量名 */
    private static final Map<String, String> SCENE_LABELS = Map.of(
            "medical", "就医问诊",
            "shopping", "购物付款",
            "transport", "问路出行",
            "government", "政务办事",
            "daily", "日常交流");

    private final LLMService llmService;
    private final ConversationMapper conversationMapper;
    private final CommunicationRecordMapper recordMapper;

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    /** 模型调用单独线程池：超时后可取消，不占用 Web 请求线程 */
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "suggest-llm");
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    public void shutdown() {
        pool.shutdownNow();
    }

    private record Entry(long at, JSONArray candidates, boolean degraded) {
    }

    /**
     * @param candidates 候选数组，元素 {text, source, score}
     * @param degraded   true 表示模型层未参与（超时/失败/未配置），仅本地与上文候选
     */
    public record Result(JSONArray candidates, boolean degraded) {
    }

    /**
     * 生成表达预测候选。
     *
     * @param userId         当前用户（会话归属校验用）
     * @param text           输入框已有文字
     * @param scene          场景 key
     * @param conversationId 当前会话 ID，可为空
     */
    public Result suggest(Long userId, String text, String scene, Long conversationId) {
        String input = text == null ? "" : text.trim();
        if (input.length() < 2) return new Result(new JSONArray(), false);

        String sceneKey = scene == null ? "" : scene.trim();
        String cacheKey = sceneKey + "|" + input;
        Entry cached = cache.get(cacheKey);
        if (cached != null && System.currentTimeMillis() - cached.at() < CACHE_TTL_MS) {
            return new Result(cached.candidates(), cached.degraded());
        }

        JSONArray merged = new JSONArray();
        List<String> contextPoints = recentPoints(userId, conversationId);

        // L3：模型层。先占位，成功则排在最前（质量最高）
        List<String> modelLines = new ArrayList<>();
        boolean degraded = false;
        try {
            String sceneLabel = SCENE_LABELS.getOrDefault(sceneKey, "");
            Future<List<String>> future = pool.submit(
                    () -> llmService.suggest(input, sceneLabel, String.join("；", contextPoints)));
            modelLines = future.get(MODEL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            degraded = true;
            log.info("表达预测模型超时（{}ms），降级为本地候选", MODEL_TIMEOUT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            degraded = true;
        } catch (Exception e) {
            degraded = true;
            log.warn("表达预测模型调用失败: {}", e.getMessage());
        }
        for (String line : modelLines) add(merged, line, "model", 0.92);

        // L2：上文候选，内容来自真实记录，只做确认式改写
        for (String point : contextPoints) {
            add(merged, point + "，麻烦您再确认一下，好吗？", "context", 0.72);
        }

        // L1'：服务端兜底句式，保证断网或模型不可用时返回的也不是空数组
        add(merged, input + "，可以麻烦您写下来给我看吗？", "local", 0.5);
        add(merged, input + "，麻烦您说慢一点，我听力不太好。", "local", 0.45);

        JSONArray result = limit(merged, 5);
        if (result.length() > 0) {
            if (cache.size() > CACHE_MAX) cache.clear();
            cache.put(cacheKey, new Entry(System.currentTimeMillis(), result, degraded));
        }
        log.debug("表达预测完成, userId={}, scene={}, len={}, candidates={}, degraded={}",
                userId, sceneKey, input.length(), result.length(), degraded);
        return new Result(result, degraded);
    }

    /**
     * 取当前会话最近 3 条记录的核心诉求作为上文。
     *
     * 只取 key_request（识别阶段已抽好的结论），不在原话里做二次推断：
     * 拼给用户的句子必须字字有出处。
     */
    private List<String> recentPoints(Long userId, Long conversationId) {
        List<String> points = new ArrayList<>();
        if (conversationId == null) return points;
        Conversation conv = conversationMapper.selectById(conversationId);
        if (conv == null || !userId.equals(conv.getUserId())) return points;
        List<CommunicationRecord> records = recordMapper.selectList(
                new LambdaQueryWrapper<CommunicationRecord>()
                        .eq(CommunicationRecord::getConversationId, conversationId)
                        .orderByDesc(CommunicationRecord::getCreatedAt)
                        .last("LIMIT 3"));
        for (CommunicationRecord r : records) {
            String point = keyRequest(r.getSummaryJson());
            // 倒序遍历记录，这里把结果按时间正序放回，读起来更顺
            if (!point.isEmpty() && !points.contains(point)) points.add(0, point);
        }
        return points;
    }

    private String keyRequest(String summaryJson) {
        if (summaryJson == null || summaryJson.isBlank()) return "";
        try {
            String v = new JSONObject(summaryJson).optString("key_request", "").trim();
            return v.length() > 30 ? v.substring(0, 30) : v;
        } catch (Exception e) {
            return "";
        }
    }

    /** 追加候选：去重、丢弃空串与超长句 */
    private void add(JSONArray arr, String text, String source, double score) {
        String v = text == null ? "" : text.trim();
        if (v.isEmpty() || v.length() > 80) return;
        for (int i = 0; i < arr.length(); i++) {
            if (v.equals(arr.getJSONObject(i).optString("text"))) return;
        }
        JSONObject o = new JSONObject();
        o.put("text", v);
        o.put("source", source);
        o.put("score", score);
        arr.put(o);
    }

    private JSONArray limit(JSONArray src, int max) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < src.length() && arr.length() < max; i++) arr.put(src.get(i));
        return arr;
    }
}
