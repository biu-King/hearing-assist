package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 沟通记录实体，对应表 communication_record。
 * 一条记录 = 一次「录音 → 转写 → 结构化摘要」的完整结果。
 *
 * 扩展说明（M1/M2/M3/M4）：
 * - conversationId：所属会话，把孤立记录聚合为"一次沟通"；
 * - language：识别语种（普通话/粤语/四川话/英语）；
 * - rawText：ASR 原始文本，含敏感信息，仅本人二次确认后可见；
 * - transcript：脱敏与纠错后的展示文本，列表与摘要一律用它；
 * - correctionsJson：纠错记录 JSON，前端展示"原文 → 纠正后"，不静默覆盖。
 */
@Data
@TableName("communication_record")
public class CommunicationRecord {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户ID */
    private Long userId;

    /** 所属会话ID（M1） */
    private Long conversationId;

    /** 识别语种标识（M4）：MANDARIN/CANTONESE/SICHUAN/ENGLISH */
    private String language;

    /**
     * 拾音方式：near（贴近说话）/ far（手机放在桌上）。
     *
     * 单独一列，不并进 language：
     *   language 是语种维度，分语种统计要靠它保持干净；
     *   拾音方式只影响当次选了哪个识别模型，是设备姿态而非语言。
     */
    private String pickupMode;

    /** 展示用转写文本（已脱敏、已按词库纠错） */
    private String transcript;

    /** ASR 原始文本（M3：含敏感信息，仅二次确认可见，禁止写入日志） */
    private String rawText;

    /** 纠错记录 JSON 数组：[{from,to,term,category}]（M2） */
    private String correctionsJson;

    /** 大模型结构化摘要，存 JSON 字符串 */
    private String summaryJson;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /**
     * 对方当面确认结果（F2 一键确认闭环）：YES / NO / PARTIAL。
     *
     * 为什么单独存一列而不是塞进 summaryJson：
     *   summaryJson 是模型产物，确认结果是「人给出的答案」，
     *   两者混在一起后既没法按确认结果筛选，也容易被摘要重写覆盖掉。
     * NULL 表示尚未确认。
     */
    private String confirmResult;

    /** 确认时间（与 confirmResult 同时写入） */
    private LocalDateTime confirmedAt;
}
