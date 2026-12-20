package org.example.service;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 敏感信息脱敏服务（M3）。
 *
 * 设计目标：手机号、身份证号、银行卡号、邮箱、详细门牌号五类信息
 * 不明文展示、不明文进入摘要、不明文写入日志。
 *
 * 误伤防护：正则匹配后做上下文校验——药品规格（0.5g）、金额（138元）
 * 这类数字不得被当作敏感信息掩码。处理顺序按"长号码优先"：
 * 身份证（18位）先于银行卡（16-19位），否则身份证会被银行卡规则先截断。
 *
 * 结果中的 masked 文本用于列表、摘要与日志；rawText 单独落库，
 * 仅本人经二次确认后可查看。
 */
@Service
public class MaskService {

    /** 手机号：1 开头的 11 位数字，前后不能紧邻数字 */
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    /** 身份证号：18 位，末位可为 X；单独分组便于保留前 6 后 4 */
    private static final Pattern ID_CARD = Pattern.compile("(?<!\\d)\\d{17}[\\dXx](?!\\d)");
    /** 银行卡号：16-19 位纯数字（放在身份证之后处理） */
    private static final Pattern BANK_CARD = Pattern.compile("(?<!\\d)\\d{16,19}(?!\\d)");
    /** 邮箱 */
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+");
    /** 详细门牌号：如 3栋2单元501室、501室 */
    private static final Pattern ADDRESS = Pattern.compile("(\\d{1,3}栋\\s*)?(\\d{1,3}单元\\s*)?\\d{1,4}室");

    /** 匹配位置之后若是剂量/金额单位，则这串数字不是敏感号码 */
    private static final Pattern SAFE_SUFFIX = Pattern.compile("^[gGmMlL元块分片粒毫升岁次天]");

    /**
     * 脱敏结果。
     *
     * @param masked 脱敏后文本，可用于展示与日志
     * @param hits   命中条数
     * @param types  命中的类型列表（用于界面提示"已隐藏 N 处个人信息"）
     */
    public record MaskResult(String masked, int hits, List<String> types) {
    }

    /** 替换规则：found 命中串，suffix 命中位置之后的原文，返回替换串或 null 表示跳过 */
    @FunctionalInterface
    private interface Replacer {
        String apply(String found, String suffix);
    }

    /**
     * 对文本执行脱敏。
     *
     * @param text 原始文本，允许为 null
     * @return {@link MaskResult}；输入为空时原样返回、hits=0
     */
    public MaskResult mask(String text) {
        if (text == null || text.isEmpty()) {
            return new MaskResult(text == null ? "" : text, 0, List.of());
        }

        List<String> types = new ArrayList<>();
        String current = text;

        // 1. 手机号 —— 保留前 3 后 4，命中后跟剂量/金额单位则跳过
        current = replace(current, PHONE, (found, suffix) -> {
            if (isSafeSuffix(suffix)) return null;
            types.add("手机号");
            return found.substring(0, 3) + "****" + found.substring(7);
        });

        // 2. 身份证 —— 保留前 6 后 4
        current = replace(current, ID_CARD, (found, suffix) -> {
            types.add("身份证号");
            return found.substring(0, 6) + "********" + found.substring(14);
        });

        // 3. 银行卡 —— 仅保留后 4 位，命中后跟金额单位则跳过
        current = replace(current, BANK_CARD, (found, suffix) -> {
            if (isSafeSuffix(suffix)) return null;
            types.add("银行卡号");
            return "**** **** **** " + found.substring(found.length() - 4);
        });

        // 4. 邮箱 —— 用户名只留首字母
        current = replace(current, EMAIL, (found, suffix) -> {
            int at = found.indexOf('@');
            String name = found.substring(0, at);
            String head = name.isEmpty() ? "" : name.substring(0, 1);
            types.add("邮箱");
            return head + "***" + found.substring(at);
        });

        // 5. 详细门牌号 —— 只隐藏房间号，保留楼栋单元便于定位
        current = replace(current, ADDRESS, (found, suffix) -> {
            types.add("门牌号");
            return found.replaceAll("\\d+(?=室)", "***");
        });

        return new MaskResult(current, types.size(), List.copyOf(types));
    }

    /** 日志专用：任何日志写入前都必须经过这里，确保原文不出网、不落盘 */
    public String logSafe(String text) {
        return mask(text).masked();
    }

    /** 逐处替换；replacer 返回 null 表示跳过该处 */
    private String replace(String text, Pattern pattern, Replacer replacer) {
        Matcher m = pattern.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String found = m.group();
            String suffix = m.end() < text.length() ? text.substring(m.end()) : "";
            String replacement = replacer.apply(found, suffix);
            if (replacement == null) {
                // 跳过：把命中原文原样写回，避免误删
                m.appendReplacement(sb, Matcher.quoteReplacement(found));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** 命中之后若是剂量/金额单位，则不是敏感号码 */
    private boolean isSafeSuffix(String suffix) {
        return !suffix.isEmpty() && SAFE_SUFFIX.matcher(suffix).find();
    }
}
