package org.example.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.SysLog;
import org.example.mapper.SysLogMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 系统日志服务（板块六 · 系统日志）。
 *
 * 设计要点：日志是「旁路」能力，写入失败绝不允许影响主业务流程，
 * 因此所有写库操作都包裹在 try/catch 中，仅告警不抛出。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LogService {

    /** 操作者类型：普通用户 */
    public static final String ACTOR_USER = "USER";
    /** 操作者类型：管理员 */
    public static final String ACTOR_ADMIN = "ADMIN";
    /** 操作者类型：系统 */
    public static final String ACTOR_SYSTEM = "SYSTEM";

    /** detail 字段的库表长度上限 */
    public static final int DETAIL_MAX_LENGTH = 500;

    /** 截断后追加的标记：让人一眼看出「后面还有，被截掉了」 */
    private static final String TRUNCATED_MARK = "…（已截断）";

    private final SysLogMapper sysLogMapper;

    /**
     * 写入一条系统日志。
     *
     * @param actorType USER / ADMIN / SYSTEM
     * @param actorId   操作者ID，可为 null
     * @param actorName 操作者名称快照，可为 null
     * @param action    动作标识，如 LOGIN
     * @param detail    详情描述
     */
    public void record(String actorType, Long actorId, String actorName, String action, String detail) {
        try {
            SysLog entry = new SysLog();
            entry.setActorType(actorType);
            entry.setActorId(actorId);
            entry.setActorName(actorName);
            entry.setAction(action);
            entry.setDetail(clipDetail(detail));
            entry.setCreatedAt(LocalDateTime.now());
            sysLogMapper.insert(entry);
        } catch (Exception e) {
            // 日志失败不影响主流程，仅记录告警
            log.warn("写入系统日志失败: action={}, detail={}", action, detail, e);
        }
    }

    /**
     * 把详情裁到库表长度以内。
     *
     * 为什么要显式标记：库表 detail 是 VARCHAR(500)，超长内容会被 MySQL 静默截断，
     * 排查时看到的是一段「看起来完整」的文字，实际后面还有内容——
     * 这比明确显示「已截断」危险得多，容易让人漏掉真正的线索。
     * 裁剪后补一个标记，读者一眼就知道后面还有。
     *
     * @param detail 原始详情
     * @return 裁剪后的详情
     */
    public static String clipDetail(String detail) {
        if (detail == null) return null;
        if (detail.length() <= DETAIL_MAX_LENGTH) return detail;
        int keep = DETAIL_MAX_LENGTH - TRUNCATED_MARK.length();
        if (keep < 0) keep = 0;
        // 不要把一个代理对劈成两半（emoji 等字符会变成乱码）
        if (keep > 0 && keep < detail.length() && Character.isHighSurrogate(detail.charAt(keep - 1))) {
            keep -= 1;
        }
        return detail.substring(0, keep) + TRUNCATED_MARK;
    }
}