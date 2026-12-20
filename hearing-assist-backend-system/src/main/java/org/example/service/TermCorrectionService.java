package org.example.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.UserTerm;
import org.example.mapper.UserTermMapper;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 个人术语词库与识别纠错服务（M2）。
 *
 * 两级纠错策略：
 * 第一级（本类实现）：确定性替换。对 ASR 原文逐词比对——
 *   ① 用户录入的易混写法（aliases）精确命中即替换；
 *   ② 长度≥3 的词做编辑距离≤1 的近似匹配（覆盖常见同音/近音错字）。
 *   命中后记录"原文 → 纠正后"，前端以悬浮提示展示，绝不静默覆盖。
 *
 * 第二级（LLMService 实现）：模型约束纠错。把词表作为约束条件交给大模型，
 *   明确要求"仅允许把下列词语替换为词表写法，不得改写其他内容"。
 *
 * 为什么不静默覆盖：听障用户无法听到原话来判断系统是否改错，
 * 保留原文并显式标注是无障碍场景下的知情权要求。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TermCorrectionService {

    /** 编辑距离近似匹配的最小词长：过短的词（如"的"）误伤率极高 */
    private static final int MIN_EDIT_DISTANCE_LENGTH = 3;

    /** 编辑距离上限 */
    private static final int MAX_EDIT_DISTANCE = 1;

    private final UserTermMapper termMapper;

    /**
     * 纠错结果。
     *
     * @param text           纠正后文本
     * @param correctionsJson 纠错记录 JSON 数组，形如 [{from,to,term,category}]
     * @param hits           命中次数
     */
    public record CorrectionResult(String text, String correctionsJson, int hits) {
    }

    /**
     * 对识别原文执行第一级确定性纠错。
     *
     * @param rawText ASR 原始文本
     * @param userId  当前用户，词库按用户隔离
     * @return {@link CorrectionResult}；无词库或无命中时 text 原样返回、hits=0
     */
    public CorrectionResult correct(String rawText, Long userId) {
        if (rawText == null || rawText.isEmpty() || userId == null) {
            return new CorrectionResult(rawText, new JSONArray().toString(), 0);
        }

        List<UserTerm> terms = termMapper.selectList(
                new LambdaQueryWrapper<UserTerm>().eq(UserTerm::getUserId, userId));
        if (terms.isEmpty()) {
            return new CorrectionResult(rawText, new JSONArray().toString(), 0);
        }

        String current = rawText;
        JSONArray corrections = new JSONArray();

        // 长词优先：避免短词先替换把长词拆散（如"二甲双胍"先于"二甲"）
        terms.sort(Comparator.comparingInt((UserTerm t) -> safeTerm(t).length()).reversed());

        for (UserTerm userTerm : terms) {
            String term = safeTerm(userTerm);
            if (term.isEmpty()) continue;

            // ① 别名精确命中
            for (String alias : parseAliases(userTerm.getAliases())) {
                if (alias.isEmpty() || alias.equals(term)) continue;
                while (current.contains(alias)) {
                    current = current.replace(alias, term);
                    corrections.put(correction(alias, term, userTerm));
                    incrementHit(userTerm);
                }
            }

            // ② 编辑距离≤1 的近似匹配（逐窗口扫描，短词跳过）
            if (term.length() >= MIN_EDIT_DISTANCE_LENGTH && current.length() >= term.length()) {
                current = correctByEditDistance(current, term, userTerm, corrections);
            }
        }

        if (corrections.length() == 0) {
            return new CorrectionResult(rawText, corrections.toString(), 0);
        }
        log.info("术语纠错命中 {} 处, userId={}", corrections.length(), userId);
        return new CorrectionResult(current, corrections.toString(), corrections.length());
    }

    /**
     * 滑动窗口扫描文本，把与 term 编辑距离≤1 的片段替换为 term。
     * 跳过已经是正确写法的片段，避免重复计数。
     */
    private String correctByEditDistance(String text, String term, UserTerm userTerm, JSONArray corrections) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int n = term.length();
        while (i < text.length()) {
            if (i + n <= text.length()) {
                String window = text.substring(i, i + n);
                if (!window.equals(term) && editDistance(window, term) <= MAX_EDIT_DISTANCE) {
                    sb.append(term);
                    corrections.put(correction(window, term, userTerm));
                    incrementHit(userTerm);
                    i += n;
                    continue;
                }
            }
            sb.append(text.charAt(i));
            i++;
        }
        return sb.toString();
    }

    /** 标准 Levenshtein 编辑距离（二维滚动数组） */
    private int editDistance(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            for (int j = 1; j <= n; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = curr; curr = tmp;
        }
        return prev[n];
    }

    /** 解析 aliases JSON 数组；格式异常时按空数组处理 */
    private List<String> parseAliases(String aliasesJson) {
        List<String> result = new ArrayList<>();
        if (aliasesJson == null || aliasesJson.isBlank()) return result;
        try {
            JSONArray arr = new JSONArray(aliasesJson);
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "").trim();
                if (!v.isEmpty()) result.add(v);
            }
        } catch (Exception e) {
            log.warn("词库 aliases 格式异常，按空处理: {}", aliasesJson);
        }
        return result;
    }

    /** 组装一条纠错记录 */
    private JSONObject correction(String from, String to, UserTerm term) {
        JSONObject o = new JSONObject();
        o.put("from", from);
        o.put("to", to);
        o.put("term", safeTerm(term));
        o.put("category", term.getCategory() == null ? "OTHER" : term.getCategory());
        return o;
    }

    /** 命中次数 +1（失败不影响主流程） */
    private void incrementHit(UserTerm term) {
        try {
            term.setHitCount((term.getHitCount() == null ? 0 : term.getHitCount()) + 1);
            termMapper.updateById(term);
        } catch (Exception e) {
            log.warn("更新词库命中次数失败: termId={}", term.getId(), e);
        }
    }

    private String safeTerm(UserTerm t) {
        return t.getTerm() == null ? "" : t.getTerm().trim();
    }

    /**
     * 供大模型约束纠错使用：把用户词表拼成提示词片段。
     * 只返回正确写法列表，明确要求模型不得改写非词表内容。
     */
    public String buildTermConstraint(Long userId) {
        if (userId == null) return "";
        List<UserTerm> terms = termMapper.selectList(
                new LambdaQueryWrapper<UserTerm>().eq(UserTerm::getUserId, userId));
        if (terms.isEmpty()) return "";
        List<String> words = new ArrayList<>();
        for (UserTerm t : terms) {
            String w = safeTerm(t);
            if (!w.isEmpty()) words.add(w);
        }
        if (words.isEmpty()) return "";
        return "\n\n【专有名词词表】下面是用户确认过的正确写法。"
                + "仅在原文出现这些词的同音/近音误写时替换为词表写法，"
                + "不得改写其他任何内容，不得润色或补充：\n"
                + String.join("、", words);
    }
}
