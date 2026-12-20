package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 表达预测反馈日志（F1 个性化排序数据源），对应表 suggest_log。
 *
 * 只记「用户对哪条候选做了什么动作」，不记任何语音原文：
 * 输入框内容本身已经是用户自愿打出的字，仍然按最短必要原则只存 200 字截断值。
 */
@Data
@TableName("suggest_log")
public class SuggestLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户ID */
    private Long userId;

    /** 场景 key */
    private String scene;

    /** 触发候选时的输入内容 */
    private String inputText;

    /** 候选句 */
    private String candidate;

    /** adopt 采用 / ignore 忽略 */
    private String action;

    /** 上报时间 */
    private LocalDateTime createdAt;
}
