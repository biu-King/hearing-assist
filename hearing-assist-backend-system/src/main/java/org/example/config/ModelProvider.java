package org.example.config;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个大模型供应商（OpenAI 兼容协议）。
 *
 * 为什么要多供应商而不是只配一个：
 *   千帆账号的额度是按模型计费的，主模型欠费会连带影响该账号下大多数模型。
 *   而讯飞星火、智谱 GLM、月之暗面等各家都提供各自的免费额度或试用额度，
 *   它们与千帆的账本完全独立——只要有一个能用，系统的模型路径就还活着。
 *   把它们并列成候选，某个家的额度耗尽时系统自动换一家，
 *   而不是整体降级成规则抽取。
 *
 * 每个供应商自带 API Key 与端点，互不通用：
 *   千帆    https://qianfan.baidubce.com/v2/chat/completions
 *   讯飞星火 https://spark-api-open.xf-yun.com/v1/chat/completions
 *   智谱GLM  https://open.bigmodel.cn/api/paas/v4/chat/completions
 *   DeepSeek https://api.deepseek.com/chat/completions
 *
 * API Key 请用环境变量注入，不要写死在配置文件里。
 */
@Data
public class ModelProvider {

    /** 展示用名称，如「百度千帆」「讯飞星火」 */
    private String name;

    /** OpenAI 兼容的对话端点 */
    private String baseUrl;

    /** 该供应商的 API Key */
    private String apiKey;

    /** 该供应商的主模型标识 */
    private String model;

    /** 该供应商的备用模型标识，按顺序尝试 */
    private List<String> fallbackModels = new ArrayList<>();

    /**
     * 是否可用：没有填 Key 的供应商直接跳过。
     * 用户只想用默认千帆时，备用供应商留空即可。
     */
    public boolean isConfigured () {
        return apiKey != null && !apiKey.isBlank()
                && baseUrl != null && !baseUrl.isBlank()
                && model != null && !model.isBlank();
    }
}
