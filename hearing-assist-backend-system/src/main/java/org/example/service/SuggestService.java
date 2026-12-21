package org.example.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.CommunicationRecord;
import org.example.entity.Conversation;
import org.example.entity.SuggestLog;
import org.example.mapper.CommunicationRecordMapper;
import org.example.mapper.ConversationMapper;
import org.example.mapper.SuggestLogMapper;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
 * 2. 模型候选（L3）：带上场景与上文调用大模型，硬超时 6.5 秒；
 *    本地候选先展示，模型超时/失败再静默降级，绝不让输入框被模型阻塞。
 *
 * 成功结果按「用户 + 场景 + 输入」缓存 5 分钟，降级结果只缓存 20 秒：
 * 既避免同一个词反复消耗额度，也允许短暂上游抖动后较快自动恢复。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SuggestService {

    /** 成功候选缓存有效期：5 分钟，与任务书约定一致 */
    private static final long CACHE_TTL_MS = 5 * 60 * 1000L;
    /** 降级结果只短缓存，避免一次网络抖动后 5 分钟内都不给模型重试机会 */
    private static final long DEGRADED_CACHE_TTL_MS = 20 * 1000L;
    /** 缓存条数上限，超过直接清空（内存远比重复调模型便宜） */
    private static final int CACHE_MAX = 500;
    /** 模型层硬超时：实测 glm-4-flash 长候选约 2.8-3.1s，3s 会在临界抖动时误降级 */
    private static final long MODEL_TIMEOUT_MS = 6500L;

    /** 场景 key → 中文标签，提示词里不出现英文 key，模型才不会把场景当变量名 */
    private static final Map<String, String> SCENE_LABELS = Map.of(
            "medical", "就医问诊",
            "bank", "银行金融",
            "shopping", "购物付款",
            "delivery", "快递外卖",
            "transport", "问路出行",
            "government", "政务办事",
            "daily", "日常交流");

    private final LLMService llmService;
    private final ConversationMapper conversationMapper;
    private final CommunicationRecordMapper recordMapper;
    private final SuggestLogMapper suggestLogMapper;

    /**
     * 服务端本地句式（L1'）：关键词 → 场景 → 完整句。
     *
     * 与前端 phrases.js 的 SUGGEST_INTENTS 是同一套意图，但这里只保留
     * 最高频的几类：服务端候选是在前端本地候选之后追加的，
     * 作用是「模型不可用时接口本身也拿得出像样的句子」，不需要全量镜像。
     */
    private record Rule(List<String> scenes, String[] keywords, String[] phrases) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(List.of("medical"), new String[]{"头晕", "头", "晕", "眩"}, new String[]{
                    "我头晕得厉害，想挂内科看一下。",
                    "我头晕有一段时间了，需要做哪些检查？"}),
            new Rule(List.of("medical"), new String[]{"疼", "痛", "难受", "不舒服"}, new String[]{
                    "我这里疼，请问应该挂哪个科？",
                    "这个疼已经好几天了，需要吃什么药？"}),
            new Rule(List.of("medical", "shopping"), new String[]{"药", "过敏", "剂量"}, new String[]{
                    "我对这种药过敏，麻烦您换一种。",
                    "这个药一天吃几次、一次几粒？"}),
            new Rule(List.of("medical"), new String[]{"挂号", "看病", "医生", "检查"}, new String[]{
                    "我想挂号看医生，请问在哪里排队？",
                    "我需要做哪些检查？大概要多少钱？"}),
            new Rule(List.of("shopping"), new String[]{"多少", "价格", "贵", "便宜", "钱"}, new String[]{
                    "请问这个多少钱？可以便宜一点吗？",
                    "可以扫码付款吗？"}),
            new Rule(List.of("shopping"), new String[]{"尺码", "换", "颜色", "大小"}, new String[]{
                    "我想换一个尺码，可以吗？",
                    "这个有别的颜色吗？"}),
            new Rule(List.of("transport"), new String[]{"怎么", "在哪", "站", "车", "地铁"}, new String[]{
                    "请问去这个地方怎么走？",
                    "麻烦您到站的时候提醒我一下，谢谢。"}),
            new Rule(List.of("government"), new String[]{"医保", "报销", "社保", "异地", "备案", "材", "办", "流程", "表"}, new String[]{
                    "请问医保报销需要准备哪些材料？",
                    "我想办理异地就医备案，请问流程是什么？",
                    "我需要办理这个业务，要带哪些材料？",
                    "这个要多久能办好？"}));

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    /** 模型调用单独线程池：超时后可取消，不占用 Web 请求线程 */
    private final ExecutorService pool = Executors.newFixedThreadPool(4, r -> {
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
        // 单个汉字也出候选：中文一个字已经能表达意图，卡在 2 字会让用户看不到建议
        if (input.isEmpty()) return new Result(new JSONArray(), false);

        String sceneKey = scene == null ? "" : scene.trim();
        // 缓存键必须带用户：个性化排序是「按人」的，跨用户共用会把别人的偏好算到头上
        String cacheKey = userId + "|" + sceneKey + "|" + input;
        Entry cached = cache.get(cacheKey);
        long cacheTtl = cached != null && cached.degraded() ? DEGRADED_CACHE_TTL_MS : CACHE_TTL_MS;
        if (cached != null && System.currentTimeMillis() - cached.at() < cacheTtl) {
            return new Result(cached.candidates(), cached.degraded());
        }

        JSONArray merged = new JSONArray();
        List<String> contextPoints = recentPoints(userId, conversationId);

        // L3：模型层。先占位，成功则排在最前（质量最高）
        List<String> modelLines = new ArrayList<>();
        boolean degraded = false;
        if (input.length() < 2) {
            // 单字歧义太大，不值得为它消耗一次模型额度，直接用本地候选
            degraded = true;
        } else {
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
        }
        for (String line : modelLines) add(merged, line, "model", 0.92);

        // L2：上文候选，内容来自真实记录，只做确认式改写
        for (String point : contextPoints) {
            add(merged, point + "，麻烦您再确认一下，好吗？", "context", 0.72);
        }

        // L4'：历史采纳复用——用户之前采纳过的句子，在相似输入下优先再出现（越用越准）
        for (String line : personalAdopted(userId, input)) {
            add(merged, line, "personal", 0.88);
        }

        // L1'：服务端兜底句式，保证断网或模型不可用时返回的也不是空数组
        addRules(merged, input, sceneKey);
        add(merged, input + "，可以麻烦您写下来给我看吗？", "local", 0.5);
        add(merged, input + "，麻烦您说慢一点，我听力不太好。", "local", 0.45);

        // 个性化：按过去反馈的 7 天半衰期权重微调排序。
        // 幅度刻意压得很小（±0.24），让「常用的一句」能提上来，又不至于
        // 把明显不相关的句子顶掉。
        JSONArray result = limit(rankByPreference(merged, preferenceWeights(userId)), 5);
        if (result.length() > 0) {
            if (cache.size() > CACHE_MAX) cache.clear();
            cache.put(cacheKey, new Entry(System.currentTimeMillis(), result, degraded));
        }
        log.debug("表达预测完成, userId={}, scene={}, len={}, candidates={}, degraded={}",
                userId, sceneKey, input.length(), result.length(), degraded);
        return new Result(result, degraded);
    }

    /**
     * 记录一次反馈：采用或忽略。
     *
     * 只写日志、不回写候选：排序在下次请求时按权重重新计算，
     * 这样「改了排序」这件事永远有一个可解释的数据来源。
     */
    public void feedback(Long userId, String text, String candidate, String action, String scene) {
        SuggestLog row = new SuggestLog();
        row.setUserId(userId);
        row.setScene(clip(scene, 32));
        row.setInputText(clip(text, 200));
        row.setCandidate(clip(candidate, 500));
        row.setAction("ignore".equals(action) ? "ignore" : "adopt");
        row.setCreatedAt(LocalDateTime.now());
        suggestLogMapper.insert(row);
        // 偏好变了：该用户的缓存立刻失效，否则要等 5 分钟才看得出排序变化
        String prefix = userId + "|";
        cache.keySet().removeIf(k -> k.startsWith(prefix));
    }

    /**
     * 历史采纳复用：取当前用户最近 30 天内采纳过的句子，
     * 当前输入与该次输入相同，或当前输入出现在该句里时，作为候选再给出来。
     *
     * 只复用用户自己采纳过的原句，不拼接、不改写，避免编造内容；
     * 上限 3 条，防止历史记录把当前场景的候选挤掉。
     */
    private List<String> personalAdopted(Long userId, String input) {
        List<String> out = new ArrayList<>();
        if (userId == null || input == null || input.isEmpty()) return out;
        List<SuggestLog> rows = suggestLogMapper.selectList(
                new LambdaQueryWrapper<SuggestLog>()
                        .eq(SuggestLog::getUserId, userId)
                        .eq(SuggestLog::getAction, "adopt")
                        .ge(SuggestLog::getCreatedAt, LocalDateTime.now().minusDays(30))
                        .orderByDesc(SuggestLog::getCreatedAt)
                        .last("LIMIT 200"));
        HashSet<String> seen = new HashSet<>();
        for (SuggestLog row : rows) {
            String candidate = row.getCandidate();
            if (candidate == null || candidate.isBlank()) continue;
            String pastInput = row.getInputText();
            boolean sameInput = pastInput != null && !pastInput.isBlank()
                    && (input.equals(pastInput) || input.contains(pastInput) || pastInput.contains(input));
            boolean containsInput = candidate.contains(input);
            if ((sameInput || containsInput) && seen.add(candidate)) {
                out.add(candidate);
                if (out.size() >= 3) break;
            }
        }
        return out;
    }

    /**
     * 计算每条候选的偏好权重（7 天半衰期）。
     *
     * adopt 记 +1、ignore 记 -0.6：负面信号略轻，
     * 因为「没点」很多时候只是没兴趣，并不等于这句话不好。
     * 只取最近 30 天、最多 500 条，避免长期数据把排序钉死。
     */
    private Map<String, Double> preferenceWeights(Long userId) {
        Map<String, Double> weights = new HashMap<>();
        if (userId == null) return weights;
        List<SuggestLog> rows = suggestLogMapper.selectList(
                new LambdaQueryWrapper<SuggestLog>()
                        .eq(SuggestLog::getUserId, userId)
                        .ge(SuggestLog::getCreatedAt, LocalDateTime.now().minusDays(30))
                        .orderByDesc(SuggestLog::getCreatedAt)
                        .last("LIMIT 500"));
        LocalDateTime now = LocalDateTime.now();
        for (SuggestLog row : rows) {
            String c = row.getCandidate();
            if (c == null || c.isBlank()) continue;
            double days = row.getCreatedAt() == null ? 0
                    : Math.max(0, Duration.between(row.getCreatedAt(), now).toMinutes() / 1440.0);
            double decay = Math.pow(0.5, days / 7.0);
            double delta = "adopt".equals(row.getAction()) ? decay : -0.6 * decay;
            weights.merge(c, delta, Double::sum);
        }
        return weights;
    }

    /** 按偏好权重微调分数并重排；无反馈时原样返回，保证排序稳定 */
    private JSONArray rankByPreference(JSONArray src, Map<String, Double> weights) {
        if (weights.isEmpty() || src.length() < 2) return src;
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < src.length(); i++) {
            JSONObject o = src.getJSONObject(i);
            Double w = weights.get(o.optString("text"));
            if (w != null && w != 0) {
                // 单次采用 +0.08：足以让「我常说的那句」越过相邻候选，
                // 又不足以把通用补全顶到场景意图句前面
                double delta = Math.max(-0.24, Math.min(0.24, w * 0.08));
                o.put("score", Math.max(0.05, Math.min(0.99, o.optDouble("score", 0.5) + delta)));
            }
            list.add(o);
        }
        // TimSort 是稳定排序：同分候选保持原有先后，列表不会无故跳动
        list.sort(Comparator.comparingDouble((JSONObject o) -> o.optDouble("score", 0)).reversed());
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) arr.put(o);
        return arr;
    }

    /** 按字符数截断，避免超过库表列宽抛 DataTooLong */
    private String clip(String s, int max) {
        if (s == null) return "";
        String v = s.trim();
        return v.length() > max ? v.substring(0, max) : v;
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

    /** 意图句式：命中关键词后按「场景内优先」排序加入 */
    private void addRules(JSONArray arr, String input, String scene) {
        for (Rule rule : RULES) {
            boolean hit = false;
            for (String k : rule.keywords()) {
                if (input.contains(k)) {
                    hit = true;
                    break;
                }
            }
            if (!hit) continue;
            boolean inScene = scene.isEmpty() || rule.scenes().contains(scene);
            String[] phrases = rule.phrases();
            for (int i = 0; i < phrases.length; i++) {
                add(arr, phrases[i], "local", (inScene ? 0.9 : 0.64) - i * 0.03);
            }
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
