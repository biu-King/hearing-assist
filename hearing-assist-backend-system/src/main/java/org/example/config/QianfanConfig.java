package org.example.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * 百度千帆（文心一言 / ERNIE 系列大模型）配置类。
 * 通过 @ConfigurationProperties 读取 application.yml 中 baidu.llm 前缀下的配置。
 */
@Configuration
@ConfigurationProperties(prefix = "baidu.llm")
@Data
public class QianfanConfig {

    /**
     * 百度千帆平台 API Key（控制台创建的 API Key，形如 bce-v3/...）
     */
    private String apiKey;

    /**
     * 使用的文心模型名称，默认 ernie-5.5-flash-preview。
     * 2026-12-07 实测：原默认的 ernie-4.5-turbo-32k 已从千帆下线（返回 invalid_model），
     * 实测可用且 JSON 结构化输出稳定、响应最快的是 ernie-5.5-flash-preview。
     * 配置项以 application.yml 为准，此处仅为兜底默认值。
     */
    private String model = "ernie-5.5-flash-preview";

    /**
     * 备用模型候选链，按顺序尝试。
     *
     * 背景（2026-12-08 实测）：账号欠费时，账号内 17 个对话模型全部返回
     * account_overdue，但 ernie-light-dt-1.0 仍可正常调用——它属于千帆的
     * 免费额度池，不受付费额度耗尽影响。用它兜底，模型路径（而非规则降级）
     * 仍能工作，不需要任何充值。
     *
     * 主模型因欠费（account_overdue）或对当前账号不可用（invalid_model）时，
     * 系统会自动切到这里的下一个候选。
     */
    private List<String> fallbackModels = new ArrayList<>();

    /**
     * 是否在请求里带 response_format={"type":"json_object"}。
     *
     * 带上它，上游会严格按提示词里的字段结构输出 JSON；不带则模型可能自行
     * 组织字段名（例如把「时间」写成 appointment_time），下游解析就取不到值。
     * 该参数是 OpenAI 兼容协议的标准项，但个别自建网关会拒绝未知参数，
     * 因此留一个开关，供应商不兼容时可关闭。
     */
    private boolean jsonMode = true;

    /**
     * 备用供应商列表，按顺序尝试。
     *
     * 每个供应商的额度账本互相独立——千帆欠费不影响讯飞星火或智谱 GLM。
     * 只要有一家可用，模型路径就还活着，不必等任何一家充值。
     * 没有填 api-key 的条目会被自动跳过，所以可以放心把示例留在配置里。
     */
    private List<ModelProvider> providers = new ArrayList<>();

    /**
     * 千帆 v2 OpenAI 兼容端点
     */
    private String baseUrl = "https://qianfan.baidubce.com/v2/chat/completions";

    /**
     * 视觉理解模型名（拍照读药 / 读单据）。
     * 默认智谱 GLM-4V-Flash（免费视觉模型）；视觉接口的报文结构（image_url 多模态内容）
     * 与文本对话不同，因此单独配置模型与端点，不复用 {@link #model}。
     */
    private String visionModel = "glm-4v-flash";

    /**
     * 视觉模型端点；留空时由 LLMService 从已配置供应商中自动寻找智谱兼容端点。
     */
    private String visionBaseUrl = "https://open.bigmodel.cn/api/paas/v4/chat/completions";

    /**
     * 视觉模型专用 API Key；留空时自动复用智谱GLM 供应商（LLM_P3_KEY）的 Key。
     */
    private String visionApiKey;
}