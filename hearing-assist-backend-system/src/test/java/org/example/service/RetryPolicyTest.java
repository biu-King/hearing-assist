package org.example.service;

import org.example.config.QianfanConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 重试判定规则测试。
 *
 * 账号欠费、模型未开通、密钥失效属于确定性失败——重试结果必然相同，
 * 只是让用户多等一倍时间。超时与连接中断才是瞬时故障，值得重试。
 *
 * 这是纯函数测试：固定输入必须得到固定判断，不依赖运行时状态或网络。
 */
class RetryPolicyTest {

    private LLMService service () {
        QianfanConfig config = new QianfanConfig();
        config.setApiKey("test-key");
        config.setBaseUrl("http://127.0.0.1:1/chat/completions");
        return new LLMService(config);
    }

    private boolean retryable (Exception e) throws Exception {
        Method m = LLMService.class.getDeclaredMethod("isRetryable", Exception.class);
        m.setAccessible(true);
        return (Boolean) m.invoke(service(), e);
    }

    @Test
    @DisplayName("瞬时故障应重试")
    void shouldRetryTransientFailures () throws Exception {
        assertTrue(retryable(new HttpTimeoutException("timeout")), "超时应重试");
        assertTrue(retryable(new ConnectException("connection reset")), "连接中断应重试");
    }

    @Test
    @DisplayName("账号与配置类失败不应重试")
    void shouldNotRetryDeterministicFailures () throws Exception {
        String[] deterministicCodes = {
                "account_overdue", "invalid_model", "invalid_token",
                "invalid_api_key", "access_denied", "401", "403"
        };
        for (String code : deterministicCodes) {
            Exception e = new IllegalStateException("上游拒绝 [" + code + "]");
            assertFalse(retryable(e), code + " 是确定性失败，不应重试");
        }
    }

    @Test
    @DisplayName("未知异常默认重试，空消息不重试")
    void shouldHandleEdgeCases () throws Exception {
        assertTrue(retryable(new IllegalStateException("返回 content 为空")),
                "未知异常可能瞬时，默认给一次重试机会");
        assertFalse(retryable(new IllegalStateException()),
                "没有错误信息的异常不应盲目重试");
    }
}
