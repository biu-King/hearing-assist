package org.example.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 敏感信息二次确认令牌。
 *
 * 要解决的问题（见《系统全面检查报告》P2-5）：
 *   原文二次查看接口原先只校验一个 confirm=true 查询参数，而这个参数由前端写死。
 *   也就是说，只要知道接口地址，任何持有会话的人都能直接绕过弹窗读到原文——
 *   「二次确认」只是界面上的一个勾，没有服务端约束。
 *
 * 现在的做法：
 *   用户在界面上点「查看原文」→ 前端向后端申请一次性令牌 → 用令牌读取原文。
 *   令牌由服务端签发，绑定「申请人 + 记录 + 用途」，有效期很短，且用过即废。
 *
 * 边界要说清楚（论文表述也按这个口径）：
 *   令牌解决的是「接口不能被随手一个 confirm=true 拿走」与「令牌可追溯、可过期、不可复用」；
 *   但它无法阻止一个已持有会话的人绕过界面直接调令牌接口——
 *   真正的用户意图确认无法由服务端单方面证明。
 *   因此它把「二次确认」从纯前端约定升级为服务端有约束的流程，
 *   并让每一次查看都有服务端日志可查；这是本系统能做到的合理强度。
 *
 * 令牌存内存：单实例部署足够；重启后旧令牌自然失效（更安全）。
 */
@Slf4j
@Service
public class ConfirmTokenService {

    /** 令牌有效期：2 分钟。够用户看完确认弹窗点一下，不够久到被截获复用 */
    public static final long TTL_MS = 2 * 60 * 1000L;

    /** 用途标识：只有申请读原文的令牌才能读原文，避免令牌被挪作他用 */
    public static final String PURPOSE_RAW = "raw";

    /** 令牌内容 → 令牌记录 */
    private final Map<String, Grant> grants = new ConcurrentHashMap<>();

    private final SecureRandom random = new SecureRandom();

    /** 实际使用的有效期（测试可注入更短的值） */
    private final long ttlMs;

    public ConfirmTokenService () {
        this(TTL_MS);
    }

    /** 测试用构造器：注入更短的有效期以验证过期行为 */
    ConfirmTokenService (long ttlMs) {
        this.ttlMs = ttlMs;
    }

    /** 本实例的令牌有效期 */
    public long ttlMs () {
        return ttlMs;
    }

    /**
     * 一张授权票据。
     *
     * @param userId   申请人
     * @param recordId 目标记录
     * @param purpose  用途
     * @param expireAt 过期时间戳
     */
    public record Grant(Long userId, Long recordId, String purpose, long expireAt) {
    }

    /**
     * 签发一次性令牌。
     *
     * @param userId   申请人
     * @param recordId 目标记录
     * @param purpose  用途
     * @return 令牌字符串
     */
    public String issue (Long userId, Long recordId, String purpose) {
        purgeExpired();
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        grants.put(token, new Grant(userId, recordId, purpose, System.currentTimeMillis() + ttlMs));
        log.info("签发二次确认令牌, userId={}, recordId={}, purpose={}", userId, recordId, purpose);
        return token;
    }

    /**
     * 校验并核销令牌。
     *
     * 无论校验通过与否，只要令牌存在就会被移除——失败的尝试同样不能重放。
     *
     * @param token    令牌
     * @param userId   当前用户
     * @param recordId 目标记录
     * @param purpose  用途
     * @return 是否有效
     */
    public boolean consume (String token, Long userId, Long recordId, String purpose) {
        if (token == null || token.isBlank()) return false;
        Grant g = grants.remove(token);
        if (g == null) return false;
        if (g.expireAt() < System.currentTimeMillis()) {
            log.info("二次确认令牌已过期, userId={}, recordId={}", userId, recordId);
            return false;
        }
        if (!g.userId().equals(userId) || !g.recordId().equals(recordId) || !g.purpose().equals(purpose)) {
            log.warn("二次确认令牌不匹配, tokenOwner={}, userId={}, recordId={}", g.userId(), userId, recordId);
            return false;
        }
        return true;
    }

    /** 清理过期令牌，避免长时间运行后堆积 */
    private void purgeExpired () {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Grant>> it = grants.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().expireAt() < now) it.remove();
        }
    }

    /** 当前有效令牌数（运维观测用） */
    public int activeCount () {
        purgeExpired();
        return grants.size();
    }
}
