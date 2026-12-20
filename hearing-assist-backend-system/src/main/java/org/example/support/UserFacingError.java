package org.example.support;

import org.json.JSONObject;

import java.util.regex.Pattern;

/**
 * 用户可见文案的净化边界。
 *
 * 为什么要单独做一层：
 *   本项目面向的是听障用户，多数人并不了解「模型」「供应商」「额度」这类词，
 *   更不该在界面上看到千帆、account_overdue、熔断、上游这些内部信息。
 *   但后端抛异常时必须带上这些细节，否则没法排查「为什么这次没有整理」。
 *   于是形成一条明确的分界线：
 *     内部细节只进日志与后台管理台；用户可见文案一律经过这里净化。
 *
 * 净化策略（从宽到严依次判断）：
 *   1. 命中技术性标记（供应商、模型、错误码、额度、熔断、上游…）→ 一律换成兜底文案；
 *   2. 超过 60 字或含换行 → 兜底文案（多半是堆栈或拼接过长的句子）；
 *   3. 其余短句（「会话不存在」「会话已关闭」这类业务提示）原样保留。
 *
 * 兜底文案的取舍：宁可笼统，也不泄漏。
 * 一句「服务暂时不可用，请稍后重试」对用户是有用的；
 * 一句「Access denied due to overdue account [account_overdue]」只会让人困惑。
 */
public final class UserFacingError {

    /** 兜底文案：任何拿不准的情况都用它 */
    public static final String DEFAULT = "服务暂时不可用，请稍后重试";

    /** 降级结果里回填给用户看的说明（不含「降级」「模型」等内部词） */
    public static final String DEGRADED_HINT = "智能整理暂时不可用，已改用原话要点";

    /**
     * 技术性标记：命中任意一个即判定该消息不可直接展示。
     *
     * 覆盖四类：
     *   供应商与模型：千帆 / 文心 / ERNIE / 讯飞 / 智谱 / GLM / DeepSeek / 模型 / 供应商 / API / Key / token
     *   额度与计费：  额度 / 欠费 / overdue / account_overdue / invalid_model
     *   内部机制：    熔断 / 降级 / 候选 / 上游 / 冷却
     *   排错痕迹：    HTTP / status / error / Exception / SQL / JSON / 空 / 栈
     */
    private static final Pattern TECHNICAL = Pattern.compile(
            "千帆|文心|ERNIE|ernie|讯飞|星火|智谱|GLM|DeepSeek|deepseek|通义|千问|混元|月之暗面|moonshot"
                    + "|供应商|大模型|模型|API|api|Key|key|token|Token"
                    + "|额度|欠费|overdue|account_overdue|invalid_model|price|pricing"
                    + "|熔断|降级|候选|上游|冷却|兜底"
                    + "|HTTP|http|status|Status|error|Error|Exception|异常|SQL|sql|JSON|json|为空|NullPointer"
                    + "|stack|Stack|栈|数据库|连接池|线程池",
            Pattern.CASE_INSENSITIVE);

    /** 单条用户可见消息的长度上限：超过多半是拼接出来的技术长句 */
    private static final int MAX_LENGTH = 60;

    private UserFacingError () {
    }

    /**
     * 把异常消息转成可展示给用户的文案。
     *
     * @param e        异常
     * @param fallback 兜底文案；传 null 用 {@link #DEFAULT}
     * @return 用户可见的中文文案
     */
    public static String of (Throwable e, String fallback) {
        String safe = fallback == null || fallback.isBlank() ? DEFAULT : fallback;
        if (e == null) return safe;
        String msg = e.getMessage();
        if (msg == null) return safe;
        msg = msg.trim();
        if (msg.isEmpty()) return safe;
        if (msg.length() > MAX_LENGTH) return safe;
        if (msg.indexOf('\n') >= 0 || msg.indexOf('\r') >= 0) return safe;
        if (TECHNICAL.matcher(msg).find()) return safe;
        return msg;
    }

    /**
     * 把异常消息转成可展示给用户的文案（用默认兜底）。
     */
    public static String of (Throwable e) {
        return of(e, DEFAULT);
    }

    /**
     * 净化摘要/教练 JSON：把降级原因换成用户能读懂的一句话。
     *
     * 为什么要单独处理而不是直接删掉这个字段：
     *   这个 JSON 同时进了数据库，也进了后台管理台的「服务日志」，
     *   那里保留原始原因是排查问题用的；而发给客户端的这份里留着
     *   「千帆」「account_overdue」这类词，就会随着接口响应流到用户眼前。
     *   所以这里只清洗外发的那一份，库里的那份保持原样。
     *
     * @param json 摘要或教练结果的 JSON 字符串
     * @return 净化后的 JSON 字符串；不是合法 JSON 时原样返回
     */
    public static String sanitizePayload (String json) {
        if (json == null || json.isEmpty()) return json;
        // 快速路径：绝大多数结果不带降级标记，不必解析。
        if (!json.contains("_degraded_reason")) return json;
        try {
            JSONObject o = new JSONObject(json);
            if (!o.has("_degraded_reason")) return json;
            o.put("_degraded_reason", DEGRADED_HINT);
            return o.toString();
        } catch (Exception e) {
            // 解析失败说明本来就不是标准 JSON，原样返回，不引入新的失败路径。
            return json;
        }
    }
}
