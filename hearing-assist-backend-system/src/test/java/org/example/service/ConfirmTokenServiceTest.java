package org.example.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 二次确认令牌的单元测试。
 *
 * 背景（《系统全面检查报告》P2-5）：读原文接口原先只校验 confirm=true，
 * 而这个参数由前端写死，等于「二次确认」没有任何服务端约束。
 * 改成服务端签发的一次性令牌后，必须保证：
 *   令牌与「申请人 + 记录 + 用途」三者绑定、只能用一次、过时作废。
 * 这组测试守住这三条。
 */
class ConfirmTokenServiceTest {

    private static final Long UID = 7L;
    private static final Long RID = 42L;

    @Test
    @DisplayName("正常流程：签发的令牌能读对应记录")
    void tokenCanBeConsumedOnce () {
        ConfirmTokenService svc = new ConfirmTokenService();
        String token = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        assertTrue(svc.consume(token, UID, RID, ConfirmTokenService.PURPOSE_RAW));
    }

    @Test
    @DisplayName("同一个令牌不能用第二次")
    void tokenIsOneTimeUse () {
        ConfirmTokenService svc = new ConfirmTokenService();
        String token = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        assertTrue(svc.consume(token, UID, RID, ConfirmTokenService.PURPOSE_RAW));
        assertFalse(svc.consume(token, UID, RID, ConfirmTokenService.PURPOSE_RAW));
    }

    @Test
    @DisplayName("别人的令牌不能用于自己的记录")
    void tokenIsBoundToOwner () {
        ConfirmTokenService svc = new ConfirmTokenService();
        String token = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        assertFalse(svc.consume(token, UID + 1, RID, ConfirmTokenService.PURPOSE_RAW));
        // 失败的尝试同样消耗掉令牌，不能重放
        assertFalse(svc.consume(token, UID, RID, ConfirmTokenService.PURPOSE_RAW));
    }

    @Test
    @DisplayName("令牌与记录绑定，不能挪到别的记录上用")
    void tokenIsBoundToRecord () {
        ConfirmTokenService svc = new ConfirmTokenService();
        String token = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        assertFalse(svc.consume(token, UID, RID + 1, ConfirmTokenService.PURPOSE_RAW));
    }

    @Test
    @DisplayName("令牌与用途绑定，不能挪作他用")
    void tokenIsBoundToPurpose () {
        ConfirmTokenService svc = new ConfirmTokenService();
        String token = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        assertFalse(svc.consume(token, UID, RID, "something-else"));
    }

    @Test
    @DisplayName("过期令牌作废")
    void expiredTokenIsRejected () {
        ConfirmTokenService svc = new ConfirmTokenService(1L);
        String token = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertFalse(svc.consume(token, UID, RID, ConfirmTokenService.PURPOSE_RAW));
    }

    @Test
    @DisplayName("空令牌与伪造令牌一律拒绝")
    void garbageTokenIsRejected () {
        ConfirmTokenService svc = new ConfirmTokenService();
        assertFalse(svc.consume(null, UID, RID, ConfirmTokenService.PURPOSE_RAW));
        assertFalse(svc.consume("", UID, RID, ConfirmTokenService.PURPOSE_RAW));
        assertFalse(svc.consume("not-a-real-token", UID, RID, ConfirmTokenService.PURPOSE_RAW));
    }

    @Test
    @DisplayName("每次签发的令牌都不同，且用后从有效集合中消失")
    void tokensAreUniqueAndConsumed () {
        ConfirmTokenService svc = new ConfirmTokenService();
        String a = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        String b = svc.issue(UID, RID, ConfirmTokenService.PURPOSE_RAW);
        assertNotEquals(a, b);
        assertEquals(2, svc.activeCount());
        svc.consume(a, UID, RID, ConfirmTokenService.PURPOSE_RAW);
        assertEquals(1, svc.activeCount());
    }
}
