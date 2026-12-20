package org.example.service;

import org.example.support.UserFacingError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用户可见文案净化的单元测试。
 *
 * 背景：本项目面向听障用户，界面上不该出现千帆、account_overdue、
 * 熔断、额度这类内部信息；但后端异常必须带这些细节才能排查。
 * 两者靠 UserFacingError 这条边界分开：内部细节进日志，用户文案被净化。
 *
 * 这组测试守的就是这条边界——一旦有人把 e.getMessage() 直接拼回接口响应，
 * 这里的断言会立刻变红。
 */
class UserFacingErrorTest {

    @Test
    @DisplayName("异常里带供应商与错误码时，界面文案换成兜底句")
    void technicalMessageIsReplaced () {
        String raw = "账号欠费或额度已耗尽（候选模型均被拒绝），请到千帆控制台充值或开通免费额度，"
                + "当前已降级为规则抽取：Access denied due to overdue account [account_overdue]";
        String out = UserFacingError.of(new IllegalStateException(raw), "生成建议失败，请稍后重试");
        assertEquals("生成建议失败，请稍后重试", out);
    }

    @Test
    @DisplayName("纯中文的业务提示原样保留，不做无谓替换")
    void businessMessageIsKept () {
        assertEquals("会话不存在", UserFacingError.of(new IllegalStateException("会话不存在")));
        assertEquals("会话已关闭", UserFacingError.of(new IllegalStateException("会话已关闭")));
    }

    @Test
    @DisplayName("超长消息与带换行的消息一律走兜底")
    void longOrMultilineMessageIsReplaced () {
        String longMsg = "会话".repeat(60);
        assertEquals(UserFacingError.DEFAULT, UserFacingError.of(new IllegalStateException(longMsg)));
        assertEquals(UserFacingError.DEFAULT, UserFacingError.of(new IllegalStateException("第一行\n第二行")));
    }

    @Test
    @DisplayName("空消息与 null 异常都走兜底")
    void emptyMessageIsReplaced () {
        assertEquals(UserFacingError.DEFAULT, UserFacingError.of(new IllegalStateException((String) null)));
        assertEquals(UserFacingError.DEFAULT, UserFacingError.of(new IllegalStateException("   ")));
        assertEquals(UserFacingError.DEFAULT, UserFacingError.of(null));
    }

    @Test
    @DisplayName("常见技术痕迹都被拦下")
    void commonTechnicalTracesAreBlocked () {
        String[] samples = {
                "上游服务暂时不可用（熔断冷却中）",
                "大模型不可用，已改用规则抽取关键信息",
                "Access denied due to overdue account",
                "HTTP 403 Forbidden",
                "SQLSyntaxErrorException",
                "返回 choices 为空",
                "当前使用的模型是 ernie-5.5-flash-preview"
        };
        for (String s : samples) {
            assertEquals(UserFacingError.DEFAULT, UserFacingError.of(new IllegalStateException(s)), s);
        }
    }

    @Test
    @DisplayName("摘要 JSON 里的降级原因被换成用户能懂的一句话")
    void degradedReasonIsSanitized () {
        String json = "{\"summary\":\"今天下午三点取结果\",\"_degraded\":true,"
                + "\"_degraded_reason\":\"账号欠费或额度已耗尽…[account_overdue]\"}";
        String out = UserFacingError.sanitizePayload(json);
        assertTrue(out.contains(UserFacingError.DEGRADED_HINT), out);
        assertFalse(out.contains("account_overdue"), out);
        assertFalse(out.contains("欠费"), out);
        // 业务字段必须原样保留
        assertTrue(out.contains("今天下午三点取结果"), out);
    }

    @Test
    @DisplayName("正常摘要与非法 JSON 原样返回，不引入新的失败路径")
    void normalPayloadIsUntouched () {
        String normal = "{\"summary\":\"医生交代了三个注意事项\",\"todos\":[\"多喝水\"]}";
        assertEquals(normal, UserFacingError.sanitizePayload(normal));
        assertEquals("not-json", UserFacingError.sanitizePayload("not-json"));
        assertEquals(null, UserFacingError.sanitizePayload(null));
    }
}
