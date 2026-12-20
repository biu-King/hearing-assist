-- ============================================================
-- V2 迁移脚本（幂等，可重复执行）
-- D3：F1 表达预测反馈日志
--
-- 执行方式：
--   mysql -h <host> -u root -p hearing_assist < db/migration_v2.sql
-- 回滚：
--   DROP TABLE IF EXISTS `suggest_log`;
-- ============================================================

CREATE TABLE IF NOT EXISTS `suggest_log` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `scene` VARCHAR(32) DEFAULT NULL COMMENT '场景 key',
  `input_text` VARCHAR(200) DEFAULT NULL COMMENT '触发候选时输入框内容',
  `candidate` VARCHAR(500) DEFAULT NULL COMMENT '候选句',
  `action` VARCHAR(16) DEFAULT NULL COMMENT 'adopt 采用 / ignore 忽略',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上报时间',
  PRIMARY KEY (`id`),
  KEY `idx_suggest_user_created` (`user_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='表达预测反馈日志';

-- ------------------------------------------------------------
-- F2 一键确认闭环：记录「对方确认结果」
-- MySQL 8 不支持 ADD COLUMN IF NOT EXISTS，改用 information_schema 判断实现幂等
-- 回滚：ALTER TABLE `communication_record` DROP COLUMN `confirm_result`, DROP COLUMN `confirmed_at`;
-- ------------------------------------------------------------
SET @has_confirm_col := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'communication_record'
    AND COLUMN_NAME = 'confirm_result'
);
SET @ddl_confirm := IF(@has_confirm_col = 0,
  'ALTER TABLE `communication_record`
     ADD COLUMN `confirm_result` VARCHAR(8) NULL COMMENT ''对方确认结果：YES/NO/PARTIAL'',
     ADD COLUMN `confirmed_at` DATETIME NULL COMMENT ''确认时间''',
  'DO 0');
PREPARE stmt_confirm FROM @ddl_confirm;
EXECUTE stmt_confirm;
DEALLOCATE PREPARE stmt_confirm;

-- ------------------------------------------------------------
-- F3 紧急沟通卡
-- 回滚：DROP TABLE IF EXISTS `emergency_card`;
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `emergency_card` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `content_json` LONGTEXT COMMENT '卡片内容 JSON',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_emergency_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='紧急沟通卡';
