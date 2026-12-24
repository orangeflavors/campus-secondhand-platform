-- ============================================================================
-- 用户侧申诉闭环（一次性升级脚本）
--
-- 新库：直接执行 database/schema.sql 即可，无需执行本文件。
-- 已有库：请先备份，再执行本脚本（不要重复执行 ALTER）：
--   mysql -u root -p --default-character-set=utf8mb4 campus_secondhand < database/migrations/20261224_appeal_closure.sql
--
-- 说明：
-- 1. 为举报补充申诉时间、复核结果、复核说明等字段，保留原处理结论不被覆盖。
-- 2. 为处置动作补充撤销信息，管理端可以区分已撤销的历史处置。
-- 3. 对旧版本已提交申诉的数据做兼容回填。旧版本复核时已覆盖 handling_result，
--    因此这里把当时的 handling_result 回填为复核说明，原处理结论保留在审计日志中。
-- ============================================================================

ALTER TABLE report
  ADD COLUMN appeal_at DATETIME DEFAULT NULL COMMENT '申诉提交时间' AFTER appeal_reason,
  ADD COLUMN appeal_resolved_at DATETIME DEFAULT NULL COMMENT '申诉复核时间' AFTER appeal_at,
  ADD COLUMN appeal_resolved_by BIGINT DEFAULT NULL COMMENT '申诉复核管理员' AFTER appeal_resolved_at,
  ADD COLUMN appeal_outcome VARCHAR(20) DEFAULT NULL COMMENT '申诉复核结果：MAINTAINED / REVOKED / CLOSED' AFTER appeal_resolved_by,
  ADD COLUMN appeal_review_reason VARCHAR(500) DEFAULT NULL COMMENT '申诉复核说明' AFTER appeal_outcome;

UPDATE report
SET appeal_at = updated_at
WHERE appeal_reason IS NOT NULL AND appeal_at IS NULL;

UPDATE report
SET appeal_outcome = CASE status
        WHEN 'UPHELD' THEN 'MAINTAINED'
        WHEN 'REJECTED' THEN 'REVOKED'
        WHEN 'CLOSED' THEN 'CLOSED'
        ELSE NULL
    END
WHERE appeal_reason IS NOT NULL AND appeal_outcome IS NULL
  AND status IN ('UPHELD', 'REJECTED', 'CLOSED');

UPDATE report
SET appeal_resolved_at = updated_at,
    appeal_review_reason = handling_result
WHERE appeal_outcome IS NOT NULL AND appeal_resolved_at IS NULL;

ALTER TABLE moderation_action
  ADD COLUMN reversed_at DATETIME DEFAULT NULL COMMENT '撤销时间（申诉复核撤销处置）' AFTER related_report_id,
  ADD COLUMN reversed_by BIGINT DEFAULT NULL COMMENT '撤销操作管理员' AFTER reversed_at,
  ADD COLUMN reversal_reason VARCHAR(500) DEFAULT NULL COMMENT '撤销原因' AFTER reversed_by,
  ADD KEY idx_action_related_report (related_report_id);
