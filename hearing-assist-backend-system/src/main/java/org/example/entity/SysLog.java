package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统日志实体，对应表 sys_log（板块六 · 系统日志）。
 * 记录登录、注册、上传、管理操作等关键动作，供管理员后台查看。
 */
@Data
@TableName("sys_log")
public class SysLog {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 操作者类型：USER / ADMIN / SYSTEM */
    private String actorType;

    /** 操作者ID（系统事件可为空） */
    private Long actorId;

    /** 操作者名称快照（用户改名后历史日志仍可读） */
    private String actorName;

    /** 动作标识，如 LOGIN / REGISTER / UPLOAD / DELETE_RECORD */
    private String action;

    /** 详情描述 */
    private String detail;

    /** 发生时间 */
    private LocalDateTime createdAt;
}