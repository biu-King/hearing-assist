-- ============================================================
-- 听障人士辅助沟通工具 - 数据库初始化脚本
-- 执行方式（命令行）：mysql -u root -p < db/schema.sql
-- 或在 Navicat / MySQL Workbench 中直接运行本文件
-- ============================================================

CREATE DATABASE IF NOT EXISTS hearing_assist
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_general_ci;

USE hearing_assist;

-- 用户表
CREATE TABLE IF NOT EXISTS `user` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `username`   VARCHAR(50)  NOT NULL COMMENT '用户名',
    `password`   VARCHAR(255) NOT NULL COMMENT '密码',
    `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `enabled`    TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用：1启用 0禁用',
    `must_change_password` TINYINT NOT NULL DEFAULT 0 COMMENT '是否必须改密：1首次登录须改密',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='用户表';

-- 沟通记录表
CREATE TABLE IF NOT EXISTS `communication_record` (
    `id`           BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`      BIGINT   NOT NULL COMMENT '所属用户ID',
    `transcript`   TEXT     NULL COMMENT '语音转写文本',
    `summary_json` LONGTEXT NULL COMMENT '大模型结构化摘要（JSON 字符串）',
    `created_at`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_created_at` (`created_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='沟通记录表';

-- 管理员表（板块六：独立于普通用户的账号体系）
CREATE TABLE IF NOT EXISTS `admin` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `username`   VARCHAR(50)  NOT NULL COMMENT '管理员用户名',
    `password`   VARCHAR(255) NOT NULL COMMENT '密码（BCrypt）',
    `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `must_change_password` TINYINT NOT NULL DEFAULT 0 COMMENT '是否必须改密：1首次登录须改密',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_admin_username` (`username`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='管理员表';

-- 系统日志表（板块六：记录关键动作，供后台查看）
CREATE TABLE IF NOT EXISTS `sys_log` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `actor_type` VARCHAR(16)  NOT NULL COMMENT '操作者类型：USER/ADMIN/SYSTEM',
    `actor_id`   BIGINT       NULL COMMENT '操作者ID',
    `actor_name` VARCHAR(64)  NULL COMMENT '操作者名称快照',
    `action`     VARCHAR(32)  NOT NULL COMMENT '动作标识，如 LOGIN/REGISTER/UPLOAD/DELETE_RECORD',
    `detail`     VARCHAR(500) NULL COMMENT '详情描述',
    `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    PRIMARY KEY (`id`),
    KEY `idx_log_created_at` (`created_at`),
    KEY `idx_log_action` (`action`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='系统日志表';

-- 初始化一个默认用户（后端在未传 userId 时默认使用 id=1）
-- 密码为 BCrypt 哈希（明文为 default），与 UserService 的 BCryptPasswordEncoder 保持一致
--
-- 【重要】这里用 INSERT IGNORE 而不是 ON DUPLICATE KEY UPDATE：
--   原写法会在每次重跑初始化脚本时把已改过的密码**重置回默认值**——
--   运维在部署时重跑一次脚本，用户刚改的强口令就被覆盖成公开口令。
--   改成 IGNORE 后，账号已存在就整行跳过，绝不覆盖已有密码。
-- must_change_password=1：初始口令属于公开信息，强制首次登录改密后才算生效。
INSERT IGNORE INTO `user` (`id`, `username`, `password`, `enabled`, `must_change_password`)
VALUES (1, 'default', '$2a$10$dadRnq2J3LNe9MJaY7fmxeHPDTGnoh5AaseqTyEVuIoCxeJeu4t4y', 1, 1);

-- 初始化一个默认管理员（用户名 admin / 密码 admin123，BCrypt 存储）
-- 同样用 INSERT IGNORE：不覆盖已有密码；初始口令首次登录必须修改。
INSERT IGNORE INTO `admin` (`id`, `username`, `password`, `must_change_password`)
VALUES (1, 'admin', '$2a$10$u2DbK.yTMkgsK7cQfrhxxesV/4NR12QiRila53usS3uUD3Qgag2Ri', 1);

-- ============================================================
-- 扩展部分：M1 会话聚合 / M2 个人术语词库 / M3 脱敏 / M4 语种
-- 本段可重复执行：建表用 IF NOT EXISTS，加列用存储过程逐列判重
-- ============================================================

-- M1：会话表。一条会话 = 一次完整的面对面沟通，聚合多轮沟通记录。
CREATE TABLE IF NOT EXISTS `conversation` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`    BIGINT       NOT NULL COMMENT '所属用户ID',
    `scene`      VARCHAR(32)  NOT NULL DEFAULT 'daily' COMMENT '场景：medical/shopping/transport/government/daily',
    `title`      VARCHAR(200) NULL COMMENT '会话标题（首轮要点自动生成）',
    `status`     VARCHAR(16)  NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN 进行中 / CLOSED 已结束',
    `turn_count` INT          NOT NULL DEFAULT 0 COMMENT '轮次计数',
    `started_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
    `ended_at`   DATETIME     NULL COMMENT '结束时间',
    `summary`    LONGTEXT     NULL COMMENT '会话级摘要 JSON：{process,conclusions,pending}',
    PRIMARY KEY (`id`),
    KEY `idx_conv_user_status` (`user_id`, `status`),
    KEY `idx_conv_started` (`started_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='会话表（一次面对面沟通）';

-- 并发约束：同一用户至多一条 OPEN 会话。
-- MySQL 8 支持函数索引，用 CASE 表达式把非 OPEN 行折叠为 NULL，NULL 不参与唯一性校验。
-- 若数据库版本较低不支持表达式索引，可省略本索引，应用层仍有校验兜底。
SET @has_expr_idx = (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'conversation'
      AND index_name = 'uk_user_open'
);
SET @sql = IF(@has_expr_idx = 0,
    'CREATE UNIQUE INDEX uk_user_open ON conversation (user_id, (CASE WHEN status = ''OPEN'' THEN 1 ELSE NULL END))',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- M2：用户个人术语词库。
CREATE TABLE IF NOT EXISTS `user_term` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`    BIGINT       NOT NULL COMMENT '所属用户ID',
    `term`       VARCHAR(100) NOT NULL COMMENT '正确写法',
    `aliases`    TEXT         NULL COMMENT '易混写法 JSON 数组',
    `category`   VARCHAR(32)  NOT NULL DEFAULT 'OTHER' COMMENT '分类：MEDICINE/PERSON/PLACE/ORG/OTHER',
    `hit_count`  INT          NOT NULL DEFAULT 0 COMMENT '命中次数',
    `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_term_user` (`user_id`),
    UNIQUE KEY `uk_user_term` (`user_id`, `term`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='用户个人术语词库（识别纠错）';

-- M1/M2/M3/M4：communication_record 新增列（逐列判重，重复执行安全）
DROP PROCEDURE IF EXISTS ha_add_column;
DELIMITER $$
CREATE PROCEDURE ha_add_column(IN p_table VARCHAR(64), IN p_col VARCHAR(64), IN p_def TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE table_schema = DATABASE() AND table_name = p_table AND column_name = p_col
    ) THEN
        SET @s = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_col, '` ', p_def);
        PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
    END IF;
END$$
DELIMITER ;

CALL ha_add_column('communication_record', 'conversation_id', 'BIGINT NULL COMMENT ''conversation id'' AFTER `user_id`');
CALL ha_add_column('communication_record', 'language', 'VARCHAR(32) NOT NULL DEFAULT ''MANDARIN'' COMMENT ''language'' AFTER `conversation_id`');
CALL ha_add_column('communication_record', 'raw_text', 'TEXT NULL COMMENT ''raw ASR text'' AFTER `transcript`');
CALL ha_add_column('communication_record', 'corrections_json', 'TEXT NULL COMMENT ''corrections JSON'' AFTER `raw_text`');
CALL ha_add_column('communication_record', 'pickup_mode', 'VARCHAR(16) NOT NULL DEFAULT ''near'' COMMENT ''拾音方式 near贴近/far放桌上'' AFTER `language`');

-- 安全：初始口令必须首次登录即改密
CALL ha_add_column('user', 'must_change_password', 'TINYINT NOT NULL DEFAULT 0 COMMENT ''1=首次登录须改密'' AFTER `enabled`');
CALL ha_add_column('admin', 'must_change_password', 'TINYINT NOT NULL DEFAULT 0 COMMENT ''1=首次登录须改密'' AFTER `created_at`');

SET @has_recv_idx = (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'communication_record'
      AND index_name = 'idx_record_conv'
);
SET @sql = IF(@has_recv_idx = 0,
    'CREATE INDEX idx_record_conv ON communication_record (conversation_id)',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

DROP PROCEDURE IF EXISTS ha_add_column;

-- 说明：新增列均允许 NULL 或带默认值，现有 17 条历史记录无需迁移即可正常读取。
-- 历史记录的 raw_text 为空，前端据此不展示"查看原文"入口。