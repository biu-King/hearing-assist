package org.example.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.Admin;
import org.example.entity.CommunicationRecord;
import org.example.entity.SysLog;
import org.example.entity.User;
import org.example.mapper.AdminMapper;
import org.example.mapper.CommunicationRecordMapper;
import org.example.mapper.SysLogMapper;
import org.example.mapper.UserMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员后台服务（板块六）。
 *
 * 职责：管理员登录校验、用户管理（列表 / 启用停用）、记录管理（列表 / 删除）、
 * 数据统计、系统日志查询。
 * 说明：管理员与普通用户使用各自独立的账号表（admin / user），互不影响。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminService {

    private final AdminMapper adminMapper;
    private final UserMapper userMapper;
    private final CommunicationRecordMapper recordMapper;
    private final SysLogMapper sysLogMapper;

    /** BCrypt 编码器，与 UserService 使用同一套哈希规则 */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * 管理员登录校验。
     *
     * @return 校验通过返回管理员实体；用户名不存在或密码错误返回 null
     */
    public Admin login(String username, String password) {
        Admin admin = adminMapper.selectOne(
                new LambdaQueryWrapper<Admin>().eq(Admin::getUsername, username));
        if (admin == null) {
            log.info("管理员登录失败：用户名不存在, username={}", username);
            return null;
        }
        if (!passwordEncoder.matches(password, admin.getPassword())) {
            log.info("管理员登录失败：密码错误, username={}", username);
            return null;
        }
        return admin;
    }

    /** 按主键查询管理员 */
    public Admin getById(Long id) {
        return id == null ? null : adminMapper.selectById(id);
    }

    /**
     * 管理员修改密码：校验旧密码后写入新密码，并解除「必须改密」标记。
     *
     * 此前管理端没有改密入口，导致初始口令 admin123 一旦启用就只能一直用下去——
     * 这是本系统里最容易被忽略的一条安全缺口，这里补上。
     *
     * @return true 表示旧密码正确且已更新
     */
    public boolean changePassword(Long id, String oldPassword, String newPassword) {
        Admin admin = getById(id);
        if (admin == null) {
            return false;
        }
        if (!passwordEncoder.matches(oldPassword, admin.getPassword())) {
            log.info("管理员修改密码失败：原密码不正确, adminId={}", id);
            return false;
        }
        Admin update = new Admin();
        update.setId(id);
        update.setPassword(passwordEncoder.encode(newPassword));
        update.setMustChangePassword(0);
        adminMapper.updateById(update);
        log.info("管理员修改密码成功, adminId={}", id);
        return true;
    }

    /** 用户列表（可按用户名模糊筛选），倒序 */
    public List<User> listUsers(String keyword) {
        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            qw.like(User::getUsername, keyword.trim());
        }
        qw.orderByDesc(User::getId);
        return userMapper.selectList(qw);
    }

    /**
     * 启用 / 停用用户账号。
     *
     * @return true 表示用户存在且已更新；false 表示用户不存在
     */
    public boolean setUserEnabled(Long userId, boolean enabled) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return false;
        }
        User update = new User();
        update.setId(userId);
        update.setEnabled(enabled ? 1 : 0);
        userMapper.updateById(update);
        log.info("管理员{}用户, userId={}", enabled ? "启用" : "停用", userId);
        return true;
    }

    /** 全部沟通记录（可按关键词筛选转写文本或摘要），倒序，最多 limit 条 */
    public List<CommunicationRecord> listRecords(String keyword, int limit) {
        LambdaQueryWrapper<CommunicationRecord> qw = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            qw.and(w -> w.like(CommunicationRecord::getTranscript, k)
                    .or().like(CommunicationRecord::getSummaryJson, k));
        }
        qw.orderByDesc(CommunicationRecord::getCreatedAt).orderByDesc(CommunicationRecord::getId);
        qw.last("LIMIT " + clampLimit(limit));
        return recordMapper.selectList(qw);
    }

    /**
     * 删除一条沟通记录（管理违规内容）。
     *
     * @return true 表示确实删除了一条记录
     */
    public boolean deleteRecord(Long recordId) {
        if (recordId == null) {
            return false;
        }
        boolean removed = recordMapper.deleteById(recordId) > 0;
        if (removed) {
            log.info("管理员删除记录, recordId={}", recordId);
        }
        return removed;
    }

    /** 用户ID → 用户名 映射，用于给记录列表补上用户名展示 */
    public Map<Long, String> usernameMap() {
        Map<Long, String> map = new HashMap<>();
        for (User u : userMapper.selectList(null)) {
            map.put(u.getId(), u.getUsername());
        }
        return map;
    }

    /** 数据统计：总用户数、总沟通次数、停用用户数、管理员数、日志数 */
    public Map<String, Object> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalUsers", userMapper.selectCount(null));
        m.put("totalRecords", recordMapper.selectCount(null));
        m.put("disabledUsers", userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getEnabled, 0)));
        m.put("totalAdmins", adminMapper.selectCount(null));
        m.put("totalLogs", sysLogMapper.selectCount(null));
        return m;
    }

    /** 最近的系统日志，倒序，最多 limit 条 */
    public List<SysLog> listLogs(int limit) {
        LambdaQueryWrapper<SysLog> qw = new LambdaQueryWrapper<>();
        qw.orderByDesc(SysLog::getId);
        qw.last("LIMIT " + clampLimit(limit));
        return sysLogMapper.selectList(qw);
    }

    /** 把外部传入的 limit 约束在 1-500，避免误传导致全表扫描 */
    private int clampLimit(int limit) {
        return Math.max(1, Math.min(limit, 500));
    }
}