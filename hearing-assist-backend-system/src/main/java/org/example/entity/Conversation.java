package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话实体（M1 会话聚合），对应表 conversation。
 *
 * 一条会话 = 一次完整的面对面沟通，聚合若干轮 communication_record。
 * 这是本课题与"通用语音转文字工具"的关键区别之一：
 * 通用工具只产出一条条孤立的转写，而本系统把"一次沟通"作为整体建模对象，
 * 支持整段回顾与会话级三段式摘要（沟通过程 / 达成结论 / 遗留事项）。
 *
 * 会话边界：用户主动结束，或同一会话 30 分钟无新记录时惰性判定为关闭。
 * 并发约束：同一用户至多一条 OPEN 会话（唯一索引 + 应用层校验双重保证）。
 */
@Data
@TableName("conversation")
public class Conversation {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户ID */
    private Long userId;

    /** 场景标识：medical/shopping/transport/government/daily */
    private String scene;

    /** 会话标题（首轮要点自动生成，允许为空） */
    private String title;

    /** 状态：OPEN 进行中 / CLOSED 已结束 */
    private String status;

    /** 轮次计数 */
    private Integer turnCount;

    /** 开始时间 */
    private LocalDateTime startedAt;

    /** 结束时间 */
    private LocalDateTime endedAt;

    /** 会话级摘要 JSON：{process, conclusions, pending} */
    private String summary;
}
