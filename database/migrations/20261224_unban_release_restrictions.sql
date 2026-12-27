-- ============================================================================
-- 历史数据修复：管理员解封时结清当时仍生效的 LIMIT/BAN 限制
--
-- 背景：
--   旧版本的“解封”只把 sys_user.account_status 改回 NORMAL，没有把旧的
--   LIMIT/BAN 处置标记为已撤销。新版本申诉撤销会按“未撤销且未到期的限制”
--   重算账户状态，因此需要先把历史解封前遗留的生效限制结清。
--
-- 新库：无需执行本文件。
-- 已有库：备份后执行一次（可重复执行，reversed_at 已存在的记录不会再次更新）：
--   mysql -u root -p --default-character-set=utf8mb4 campus_secondhand < database/migrations/20261224_unban_release_restrictions.sql
--
-- 执行前预览将受影响的旧限制：
--   SELECT a.id, a.target_id, a.action_type, a.created_at,
--          u.id AS unban_id, u.created_at AS unban_at
--   FROM moderation_action a
--   JOIN (
--       SELECT target_id, MAX(id) AS unban_id
--       FROM moderation_action
--       WHERE target_type = 'USER' AND action_type = 'UNBAN'
--       GROUP BY target_id
--   ) latest_unban ON latest_unban.target_id = a.target_id AND a.id < latest_unban.unban_id
--   JOIN moderation_action u ON u.id = latest_unban.unban_id
--   WHERE a.target_type = 'USER'
--     AND a.action_type IN ('LIMIT', 'BAN')
--     AND a.reversed_at IS NULL
--     AND (a.effective_to IS NULL OR a.effective_to > u.created_at);
--
-- 说明：
--   1. 只处理每个用户“最近一次 UNBAN 之前”创建、且当时仍未到期的 LIMIT/BAN；
--      UNBAN 之后再次产生的限制不会被本次回填影响。
--   2. 只回填历史处置记录，不直接改 sys_user.account_status。回填后如发现账户
--      仍停留在 BANNED/LIMITED，请管理员在用户管理执行一次“解封”，由新代码
--      按剩余生效限制重算；不要手改账户状态。
--   3. 本脚本不修改表结构。
-- ============================================================================

START TRANSACTION;

UPDATE moderation_action a
JOIN (
    SELECT target_id, MAX(id) AS unban_id
    FROM moderation_action
    WHERE target_type = 'USER' AND action_type = 'UNBAN'
    GROUP BY target_id
) latest_unban ON latest_unban.target_id = a.target_id AND a.id < latest_unban.unban_id
JOIN moderation_action u ON u.id = latest_unban.unban_id
SET a.reversed_at = u.created_at,
    a.reversed_by = u.operator_id,
    a.reversal_reason = LEFT(CONCAT('历史数据修正：对应解封记录 #', u.id), 500)
WHERE a.target_type = 'USER'
  AND a.action_type IN ('LIMIT', 'BAN')
  AND a.reversed_at IS NULL
  AND (a.effective_to IS NULL OR a.effective_to > u.created_at);

COMMIT;

-- 执行后核查：仍被当作“生效中”的 LIMIT/BAN 不应早于该用户最近一次解封。
-- SELECT a.id, a.target_id, a.action_type, a.created_at, a.effective_to
-- FROM moderation_action a
-- WHERE a.target_type = 'USER'
--   AND a.action_type IN ('LIMIT', 'BAN')
--   AND a.reversed_at IS NULL
--   AND (a.effective_to IS NULL OR a.effective_to > NOW())
-- ORDER BY a.target_id, a.id;
