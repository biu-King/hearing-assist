package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理员实体，对应表 admin（板块六：独立于普通用户的账号体系）。
 */
@Data
@TableName("admin")
public class Admin {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 管理员用户名 */
    private String username;

    /** 密码（BCrypt 单向哈希） */
    private String password;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /**
     * 是否必须先改密码：1 = 是。
     *
     * 管理端的初始口令同样是公开信息，登录后必须先改密。
     */
    private Integer mustChangePassword;
}