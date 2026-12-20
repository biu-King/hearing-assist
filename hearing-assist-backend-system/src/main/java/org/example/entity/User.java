package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户实体，对应表 user。
 */
@Data
@TableName("user")
public class User {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户名 */
    private String username;

    /** 密码 */
    private String password;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 是否启用：1启用 0禁用（被管理员停用后不可登录） */
    private Integer enabled;

    /**
     * 是否必须先改密码：1 = 是。
     *
     * 初始账号的默认口令是公开信息（写在初始化脚本里），
     * 所以给这类账号打上标记，登录后强制先改密才能继续使用。
     */
    private Integer mustChangePassword;
}