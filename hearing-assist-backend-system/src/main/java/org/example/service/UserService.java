package org.example.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.User;
import org.example.mapper.UserMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 用户账号服务（阶段六 · 板块一）。
 *
 * 职责：注册（用户名查重 + BCrypt 加密落库）、登录校验、按ID查询、修改密码。
 * 设计要点：
 *   1. 密码全程不明文落库，统一使用 BCrypt 单向哈希；
 *   2. 对外只暴露 User 实体，由 Controller 组装响应，响应体绝不包含 password；
 *   3. 不做第三方登录、不做找回密码（遵循板块一的简化原则）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    /** 用户表 Mapper（MyBatis-Plus BaseMapper，自带 CRUD） */
    private final UserMapper userMapper;

    /**
     * BCrypt 编码器：线程安全，可作为单例复用。
     * 仅使用 spring-security-crypto 的加密能力，不涉及安全过滤器链。
     */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** 用户名是否已被占用 */
    public boolean existsByUsername(String username) {
        return userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username)) > 0;
    }

    /**
     * 注册新用户：密码经 BCrypt 加密后落库。
     * 调用前请先用 {@link #existsByUsername(String)} 查重。
     */
    public User register(String username, String password) {
        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(password));
        user.setCreatedAt(LocalDateTime.now());
        userMapper.insert(user);
        log.info("用户注册成功, userId={}, username={}", user.getId(), username);
        return user;
    }

    /**
     * 登录校验。
     *
     * @return 校验通过返回用户实体；用户名不存在或密码错误返回 null
     */
    public User login(String username, String password) {
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (user == null) {
            log.info("登录失败：用户名不存在, username={}", username);
            return null;
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            log.info("登录失败：密码错误, username={}", username);
            return null;
        }
        return user;
    }

    /** 按主键查询用户 */
    public User getById(Long id) {
        return id == null ? null : userMapper.selectById(id);
    }

    /**
     * 修改密码：先校验旧密码，再加密写入新密码。
     *
     * @return true 表示旧密码正确且已更新；false 表示用户不存在或旧密码错误
     */
    public boolean changePassword(Long id, String oldPassword, String newPassword) {
        User user = getById(id);
        if (user == null) {
            return false;
        }
        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            log.info("修改密码失败：原密码不正确, userId={}", id);
            return false;
        }
        User update = new User();
        update.setId(id);
        update.setPassword(passwordEncoder.encode(newPassword));
        // 改密完成即解除「必须改密」标记，否则用户会被反复拦在改密页
        update.setMustChangePassword(0);
        userMapper.updateById(update);
        log.info("修改密码成功, userId={}", id);
        return true;
    }
}