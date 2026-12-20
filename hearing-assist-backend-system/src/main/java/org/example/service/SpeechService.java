package org.example.service;

import com.baidu.aip.speech.AipSpeech;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.net.SocketTimeoutException;
import java.util.HashMap;
import java.util.Map;

/**
 * 语音识别服务。
 * 负责调用百度 AipSpeech 客户端，将本地音频文件转换为文字。
 *
 * 稳定性设计（阶段四）：
 *   不再只返回一句「识别失败」的字符串，而是返回 {@link AsrResult}，
 *   携带 machine 可判定的失败原因（reason）与是否值得重试（retryable）。
 *   上层据此决定：直接提示用户重录，还是自动重试，或降级展示。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpeechService {

    /** 兼容旧调用方的失败前缀（TestController 仍以字符串判断成败） */
    public static final String FAIL_PREFIX = "识别失败";

    /**
     * 由 BaiduSpeechConfig 注入的百度语音客户端单例。
     * 配合 @RequiredArgsConstructor，Lombok 会自动生成包含此字段的构造器，
     * Spring 据此完成构造器注入。
     */
    private final AipSpeech aipSpeech;

    /**
     * 语音识别结果。
     *
     * @param success   是否识别成功
     * @param text      成功时的识别文本
     * @param reason    失败原因分类：TIMEOUT / AUTH / AUDIO_QUALITY / AUDIO_FORMAT /
     *                  AUDIO_TOO_LONG / NO_SPEECH / UPSTREAM
     * @param message   失败时面向用户的中文提示
     * @param retryable 失败是否值得重试（瞬时故障为 true，配置/音频类问题为 false）
     */
    public record AsrResult(boolean success, String text, String reason, String message, boolean retryable) {

        public static AsrResult ok(String text) {
            return new AsrResult(true, text, null, null, false);
        }

        public static AsrResult fail(String reason, String message, boolean retryable) {
            return new AsrResult(false, null, reason, message, retryable);
        }
    }

    /**
     * 兼容旧签名的识别方法：识别失败时返回以「识别失败」开头的字符串。
     * 新代码请优先使用 {@link #recognize(String)} 以拿到结构化失败信息。
     *
     * @param filePath 本地音频文件绝对路径，目前仅支持 wav 格式、采样率 16000Hz
     * @return 识别成功返回文字；失败返回 "识别失败: " + 中文原因
     */
    public String recognizeAudio(String filePath) {
        AsrResult result = recognize(filePath);
        return result.success() ? result.text() : FAIL_PREFIX + ": " + result.message();
    }

    /** 识别语种 → 百度 dev_pid 映射（M4 多方言/语种识别） */
    public static final Map<String, Integer> DEV_PID_MAP = Map.of(
            "MANDARIN", 1537,     // 普通话
            "CANTONESE", 1637,    // 粤语
            "SICHUAN", 1837,      // 四川话
            "ENGLISH", 1737       // 英语
    );

    /**
     * 远场拾音的 dev_pid：1536 远场版（账号内免费可用）。
     *
     * 为什么要单独一档：
     *   1537 短语音（近场）是「手机贴在嘴边」训练的，
     *   而真实场景经常是手机放在柜台或桌上——对方隔着一张桌子说话。
     *   远场版针对这种距离做了训练，代价是标点略少。
     *   用户不用知道 dev_pid 是什么，只需要告诉我们「手机是贴着还是放着」。
     */
    public static final int DEV_PID_FAR = 1536;

    /** 拾音方式：贴近说话 */
    public static final String PICKUP_NEAR = "near";
    /** 拾音方式：手机放在桌上 */
    public static final String PICKUP_FAR = "far";

    /**
     * 按语种与拾音方式选择识别模型。
     *
     * 远场版目前只有普通话一种；选其它语种时回落该语种自己的模型
     * （总比把粤语当普通话识别要好）。
     *
     * @param language 语种标识
     * @param pickup   拾音方式：near / far
     * @return dev_pid
     */
    public static int devPidOf (String language, String pickup) {
        String lang = language == null ? "MANDARIN" : language.trim().toUpperCase();
        // 非法语种统一回落普通话（与入库时的归一口径保持一致）
        if (!DEV_PID_MAP.containsKey(lang)) lang = "MANDARIN";
        boolean far = PICKUP_FAR.equalsIgnoreCase(pickup == null ? "" : pickup.trim());
        if (far && "MANDARIN".equals(lang)) {
            return DEV_PID_FAR;
        }
        return DEV_PID_MAP.get(lang);
    }

    /**
     * 识别本地音频文件为文字（默认普通话，兼容旧调用方）。
     *
     * @param filePath 本地音频文件绝对路径，wav / 16000Hz
     * @return {@link AsrResult}
     */
    public AsrResult recognize(String filePath) {
        return recognize(filePath, "MANDARIN");
    }

    /**
     * 按指定语种识别音频（M4）。
     *
     * @param filePath 本地音频文件绝对路径
     * @param language 语种标识：MANDARIN/CANTONESE/SICHUAN/ENGLISH；非法值回落普通话
     * @return {@link AsrResult}
     */
    public AsrResult recognize(String filePath, String language) {
        return recognize(filePath, language, PICKUP_NEAR);
    }

    /**
     * 按语种与拾音方式识别音频。
     *
     * @param filePath 本地音频文件绝对路径
     * @param language 语种标识：MANDARIN/CANTONESE/SICHUAN/ENGLISH；非法值回落普通话
     * @param pickup   拾音方式：near（贴近）/ far（放在桌上）
     * @return {@link AsrResult}
     */
    public AsrResult recognize(String filePath, String language, String pickup) {
        int devPid = devPidOf(language, pickup);
        try {
            log.info("开始识别音频, filePath={}, language={}, pickup={}, devPid={}",
                    filePath, language, pickup, devPid);

            // 百度 SDK 调用：asr(文件路径, 格式, 采样率, 额外参数)
            // 第四参数类型为 HashMap<String,Object>，dev_pid 指定识别语种模型
            HashMap<String, Object> params = new HashMap<>();
            params.put("dev_pid", devPid);
            JSONObject result = aipSpeech.asr(filePath, "wav", 16000, params);

            if (result == null) {
                log.error("百度 ASR 返回结果为空");
                return AsrResult.fail("UPSTREAM", "语音服务无响应，请稍后重试", true);
            }

            log.info("百度 ASR 原始返回: {}", result);

            // 百度 SDK 返回字段兼容两种格式：
            //   新版：error_code / error_msg
            //   旧版：err_no   / err_msg
            int errNo;
            String errMsg;
            if (result.has("error_code")) {
                errNo = result.optInt("error_code", -1);
                errMsg = result.optString("error_msg", "未知错误");
            } else {
                errNo = result.optInt("err_no", -1);
                errMsg = result.optString("err_msg", "未知错误");
            }

            if (errNo == 0) {
                JSONArray arr = result.optJSONArray("result");
                if (arr != null && arr.length() > 0) {
                    String text = arr.getString(0);
                    log.info("识别成功, text={}", text);
                    return AsrResult.ok(text);
                }
                // err_no=0 但 result 为空，通常意味着整段是静音或极短噪声
                log.warn("识别成功但 result 数组为空（疑似静音）");
                return AsrResult.fail("NO_SPEECH", "没有听清，请靠近麦克风再说一次", true);
            }

            log.warn("识别失败, err_no={}, err_msg={}", errNo, errMsg);
            return classify(errNo, errMsg);

        } catch (Exception e) {
            if (isTimeout(e)) {
                log.error("音频识别超时, filePath={}", filePath, e);
                return AsrResult.fail("TIMEOUT", "语音识别超时，请重试", true);
            }
            log.error("音频识别异常, filePath={}", filePath, e);
            return AsrResult.fail("UPSTREAM", "语音识别服务异常，请稍后重试", true);
        }
    }

    /**
     * 把百度返回的 err_no 归类为可操作的失败原因。
     * 错误码含义参考百度语音官方文档。
     */
    private AsrResult classify(int errNo, String errMsg) {
        switch (errNo) {
            // 鉴权/配额类：重试无用，必须去控制台处理
            case 3302: // 鉴权失败
            case 6:    // 无权限访问（应用未开通该服务）
            case 100:  // 无效的 access token
            case 110:  // access token 过期
            case 111:  // access token 无效
                return AsrResult.fail("AUTH", "语音识别服务未授权，请检查百度控制台的应用配置与配额", false);

            // 超时类：值得重试
            case 3304: // 用户请求超时
                return AsrResult.fail("TIMEOUT", "语音识别超时，请重试", true);

            // 服务端瞬时故障：值得重试
            case 3303: // 语音服务器后端问题
            case 3305: // 请求并发超限
            case 3307: // 语音服务器后端问题
                return AsrResult.fail("UPSTREAM", "语音服务繁忙，请稍后重试", true);

            // 音频质量类：重录即可
            case 3301: // 音频质量过差
                return AsrResult.fail("AUDIO_QUALITY", "录音质量过差，请在安静环境重新录制", true);

            // 音频格式类：参数错误，重试同样参数无意义
            case 3308: // 音频数据问题
            case 3309: // 音频格式错误
            case 3311: // 音频文件格式不合法
            case 3312: // 音频文件参数错误
                return AsrResult.fail("AUDIO_FORMAT", "音频格式不受支持，请重新录制", false);

            case 3310: // 音频过长
                return AsrResult.fail("AUDIO_TOO_LONG", "录音过长，请缩短后重试", false);

            default:
                return AsrResult.fail("UPSTREAM", "语音识别失败：" + errMsg, true);
        }
    }

    /**
     * 判断异常链中是否存在超时类异常。
     * 百度 SDK 底层走 HTTP，超时通常表现为 SocketTimeoutException
     * 或被包装成 message 含 "timed out" 的异常。
     */
    private boolean isTimeout(Throwable e) {
        Throwable cur = e;
        while (cur != null) {
            if (cur instanceof SocketTimeoutException) {
                return true;
            }
            String msg = cur.getMessage();
            if (msg != null && msg.toLowerCase().contains("timed out")) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}