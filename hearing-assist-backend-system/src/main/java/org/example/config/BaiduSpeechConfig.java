package org.example.config;

import com.baidu.aip.speech.AipSpeech;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 百度语音 SDK 配置类。
 * 通过 @ConfigurationProperties 读取 application.yml 中 baidu.speech 前缀下的配置，
 * 并对外暴露一个单例的 AipSpeech 客户端。
 */
@Configuration
@ConfigurationProperties(prefix = "baidu.speech")
@Data
public class BaiduSpeechConfig {

    /** 建立连接超时：5 秒，超过说明网络不可达，快速失败交由上层降级 */
    private static final int CONNECTION_TIMEOUT_MS = 5_000;

    /** 读取响应超时：15 秒，覆盖一段短语音的上传与识别耗时 */
    private static final int SOCKET_TIMEOUT_MS = 15_000;

    /**
     * 百度语音 App ID
     */
    private String appId;

    /**
     * 百度语音 API Key
     */
    private String apiKey;

    /**
     * 百度语音 Secret Key
     */
    private String secretKey;

    /**
     * 创建 AipSpeech 客户端单例。
     * 注意：如果 yml 中的值仍是占位符 YOUR_APP_ID 等，运行时调用会失败，
     * 启动前请确保已替换为真实密钥。
     *
     * 稳定性说明：必须显式设置超时。SDK 默认无超时兜底，
     * 一旦百度侧网络异常，请求线程会长时间挂起，导致前端一直处于「识别中」。
     */
    @Bean
    public AipSpeech aipSpeech() {
        // AipSpeech 构造参数顺序固定为：appId, apiKey, secretKey
        AipSpeech client = new AipSpeech(appId, apiKey, secretKey);
        client.setConnectionTimeoutInMillis(CONNECTION_TIMEOUT_MS);
        client.setSocketTimeoutInMillis(SOCKET_TIMEOUT_MS);
        return client;
    }
}
