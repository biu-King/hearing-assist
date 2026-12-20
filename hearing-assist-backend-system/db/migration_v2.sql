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
