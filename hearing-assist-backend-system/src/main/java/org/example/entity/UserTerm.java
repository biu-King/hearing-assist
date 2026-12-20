package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户个人术语词库实体（M2 识别纠错），对应表 user_term。
 *
 * 用于解决药名、地名、人名等专有名词被 ASR 误识别的问题——
 * 这是通用语音识别工具的结构性短板：它们面向通用语料，
 * 无法知道"二甲双胍""布洛芬"对用户而言是必须写对的词。
 *
 * term     正确写法（用户录入的标准词）
 * aliases  易混写法数组（同音/近音/形近），JSON 字符串
 * category 分类：药品/人名/地名/机构/其他
 */
@Data
@TableName("user_term")
public class UserTerm {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户ID */
    private Long userId;

    /** 正确写法 */
    private String term;

    /** 易混写法 JSON 数组，如 ["二甲双瓜","二甲双呱"] */
    private String aliases;

    /** 分类：MEDICINE/PERSON/PLACE/ORG/OTHER */
    private String category;

    /** 命中次数，用于统计与排序 */
    private Integer hitCount;

    /** 创建时间 */
    private LocalDateTime createdAt;
}
