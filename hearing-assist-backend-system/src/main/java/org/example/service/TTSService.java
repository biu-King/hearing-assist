package org.example.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.config.BaiduSpeechConfig;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 后端语音合成服务（M6）。
 *
 * 解决的真实缺陷：浏览器原生 speechSynthesis 在 iOS Safari 与微信内置浏览器上
 * 经常不可用或需要用户手势才能发声。改由服务端调用百度语音合成，
 * 把 mp3 音频流交给前端用 &lt;audio&gt; 元素播放，原生合成仅作兜底。
 *
 * 成本控制：相同文本（含音色/语速参数）按 SHA-256 哈希缓存合成结果，
 * 避免同一句常用语重复计费。缓存设上限，防止长期运行内存膨胀。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TTSService {

    /** 百度语音合成 REST 端点 */
    private static final String TTS_URL = "https://tsn.baidu.com/text2audio";

    /** 缓存条目上限 */
    private static final int MAX_CACHE_SIZE = 300;

    /** 请求超时 */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    /** 访问令牌兜底有效期：30 天（百度 access_token 的标准有效期） */
    private static final long DEFAULT_TOKEN_TTL_SECONDS = 30L * 24 * 3600;

    /** 令牌提前作废余量：5 分钟，避免边界上拿到已失效的令牌 */
    private static final long TOKEN_EXPIRE_MARGIN_SECONDS = 300L;

    /** 音色映射：前端友好名 → 百度 per 参数 */
    private static final Map<String, Integer> VOICE_MAP = Map.of(
            "female", 0,   // 度小美
            "male", 1,     // 度小宇
            "xiaomei", 3,  // 度小美（新中国风）
            "xiaoyu", 4    // 度小宇（清新）
    );

    /** 语速映射：前端档位 → 百度 spd 参数（0-15） */
    private static final Map<String, Integer> SPEED_MAP = Map.of(
            "slow", 3,
            "normal", 5,
            "fast", 8
    );

    private final BaiduSpeechConfig baiduSpeechConfig;

    /** 合成结果缓存：key = 文本+音色+语速的哈希，value = mp3 字节 */
    private final ConcurrentHashMap<String, byte[]> cache = new ConcurrentHashMap<>();

    /** 缓存的访问令牌（null 表示未缓存） */
    private volatile String cachedToken;

    /** 缓存令牌的到期时间戳 */
    private volatile long tokenExpireAt;

    /**
     * 合成结果。
     *
     * @param audio mp3 字节流，失败时为空数组
     * @param fromCache 是否命中缓存
     * @param error 失败原因，成功时为 null
     */
    public record TtsResult(byte[] audio, boolean fromCache, String error) {
        public boolean success() { return error == null && audio != null && audio.length > 0; }
    }

    /**
     * 合成文本为语音。
     *
     * @param text  待合成文本，最长 1024 字节（百度限制），此处截断保护
     * @param voice 音色：female/male/xiaomei/xiaoyu
     * @param speed 语速：slow/normal/fast
     * @return {@link TtsResult}
     */
    public TtsResult synthesize(String text, String voice, String speed) {
        if (text == null || text.isBlank()) {
            return new TtsResult(new byte[0], false, "文本内容为空");
        }
        String safeText = text.length() > 500 ? text.substring(0, 500) : text;
        String safeVoice = VOICE_MAP.containsKey(voice) ? voice : "female";
        String safeSpeed = SPEED_MAP.containsKey(speed) ? speed : "normal";

        String key = cacheKey(safeText, safeVoice, safeSpeed);
        byte[] cached = cache.get(key);
        if (cached != null) {
            log.debug("TTS 缓存命中, key={}, bytes={}", key.substring(0, 8), cached.length);
            return new TtsResult(cached, true, null);
        }

        try {
            byte[] audio = callBaiduTts(safeText, safeVoice, safeSpeed);
            if (audio == null || audio.length == 0) {
                return new TtsResult(new byte[0], false, "语音合成服务返回空结果");
            }
            if (cache.size() >= MAX_CACHE_SIZE) cache.clear();
            cache.put(key, audio);
            return new TtsResult(audio, false, null);
        } catch (Exception e) {
            log.warn("语音合成失败: {}", e.getMessage(), e);
            return new TtsResult(new byte[0], false, "语音合成失败：" + e.getMessage());
        }
    }

    /**
     * 调用百度语音合成 REST API。
     * 流程：用 apiKey + secretKey 换取 access_token → 携带 token 请求 tsn 端点。
     */
    private byte[] callBaiduTts(String text, String voice, String speed) throws Exception {
        String token = fetchAccessToken();
        if (token == null) throw new IllegalStateException("无法获取语音服务令牌");

        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build();

        // 百度 TTS 端点要求 application/x-www-form-urlencoded 表单编码，
        // 不能发送 JSON 字符串（否则返回 err_no=501 parameter error）。
        String form = "tex=" + java.net.URLEncoder.encode(text, StandardCharsets.UTF_8)
                + "&tok=" + java.net.URLEncoder.encode(token, StandardCharsets.UTF_8)
                + "&cuid=hearing-assist-web"
                + "&ctp=1"                       // 客户端类型：web
                + "&lan=zh"                      // 中文
                + "&per=" + VOICE_MAP.get(voice) // 音色
                + "&spd=" + SPEED_MAP.get(speed) // 语速
                + "&pit=5"                       // 音调
                + "&vol=8";                      // 音量

        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(TTS_URL))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(form))
                .timeout(REQUEST_TIMEOUT)
                .build();

        java.net.http.HttpResponse<byte[]> response = client.send(
                request, java.net.http.HttpResponse.BodyHandlers.ofByteArray());

        String contentType = response.headers().firstValue("Content-Type").orElse("");
        if (response.statusCode() != 200 || contentType.contains("json")) {
            String err = new String(response.body(), StandardCharsets.UTF_8);
            log.warn("百度 TTS 返回错误: status={}, body={}", response.statusCode(), err);
            throw new IllegalStateException("语音合成服务异常");
        }
        return response.body();
    }

    /**
     * 用语音凭证换取 access_token，并缓存到过期前。
     *
     * 为什么要缓存：
     *   百度的 access_token 有效期 30 天（响应里带 expires_in），
     *   原实现每次合成都重新换一次令牌——多一次 HTTPS 往返，
     *   而合成本身只要几百毫秒，令牌往返占了不小比例，
     *   在弱网环境（正是本系统的主要使用环境）会明显拖慢朗读。
     *
     * 过期处理：按 expires_in 提前 5 分钟作废，留出重取余量；
     * 若百度未返回 expires_in，则按 30 天兜底。
     */
    private String fetchAccessToken() throws Exception {
        long now = System.currentTimeMillis();
        String cached = cachedToken;
        if (cached != null && now < tokenExpireAt) {
            return cached;
        }
        String url = "https://aip.baidubce.com/oauth/2.0/token"
                + "?grant_type=client_credentials"
                + "&client_id=" + java.net.URLEncoder.encode(baiduSpeechConfig.getApiKey(), StandardCharsets.UTF_8)
                + "&client_secret=" + java.net.URLEncoder.encode(baiduSpeechConfig.getSecretKey(), StandardCharsets.UTF_8);

        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build();
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(url))
                .POST(java.net.http.HttpRequest.BodyPublishers.noBody())
                .timeout(REQUEST_TIMEOUT)
                .build();
        java.net.http.HttpResponse<String> response = client.send(
                request, java.net.http.HttpResponse.BodyHandlers.ofString());
        JSONObject json = new JSONObject(response.body());
        String token = json.optString("access_token", null);
        if (token != null && !token.isBlank()) {
            long expiresIn = json.optLong("expires_in", DEFAULT_TOKEN_TTL_SECONDS);
            // 提前 5 分钟作废，留出重取余量，避免边界上拿到已失效的令牌
            cachedToken = token;
            tokenExpireAt = System.currentTimeMillis() + Math.max(0, expiresIn - TOKEN_EXPIRE_MARGIN_SECONDS) * 1000L;
            log.debug("已获取并缓存语音访问令牌，有效期约 {} 秒", expiresIn);
        }
        return token;
    }

    /** 生成缓存键：文本 + 音色 + 语速的 SHA-256 */
    private String cacheKey(String text, String voice, String speed) {
        try {
            String raw = text + "|" + voice + "|" + speed;
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString((text + voice + speed).hashCode());
        }
    }
}
