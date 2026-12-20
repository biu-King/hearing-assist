package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 紧急沟通卡（F3），对应表 emergency_card。
 *
 * 内容为一段 JSON 文本：姓名、血型、病史、过敏、用药、联系人等。
 * 存 JSON 而不是拆字段，是因为不同用户的卡片条目差异很大
 * （有人只需要过敏信息，有人需要完整病史），拆列会逼着所有人填写无关字段。
 */
@Data
@TableName("emergency_card")
public class EmergencyCard {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户ID（唯一） */
    private Long userId;

    /** 卡片内容 JSON */
    private String contentJson;

    /** 最后更新时间 */
    private LocalDateTime updatedAt;
}
