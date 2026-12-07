-- MariaDB. Select the minecraft database in the vseBD instance.
-- Requires stats_v2_2026_10.sql and stats_v3_mod_version.sql. Apply manually to enable the reports.
-- Run with the SQL client using UTF-8. Existing match rows retain NULL for stamina.
SET NAMES utf8mb4;

ALTER TABLE mr_stats_players
  ADD COLUMN IF NOT EXISTS stamina_metrics LONGTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin
    GENERATED ALWAYS AS (JSON_EXTRACT(metrics, '$.stamina')) VIRTUAL AFTER metrics;

INSERT INTO mr_stats_catalog(kind, code, name, team) VALUES
  ('class', 'helsing', 'Хельсинг', 'survivor'),
  ('class', 'techies', 'Течис', 'survivor'),
  ('class', 'forester', 'Лесничий', 'survivor'),
  ('class', 'engineer', 'Инженер', 'survivor'),
  ('class', 'warden', 'Варден', 'maniac'),
  ('class', 'scp_173', 'SCP-173', 'maniac'),
  ('perk', 'dash', 'Кувырок', 'all')
ON DUPLICATE KEY UPDATE name=VALUES(name), team=VALUES(team);

CREATE OR REPLACE VIEW mr_stats_stamina_balance AS
SELECT c.code, m.mod_version, m.mod_stats_version, m.match_type, p.team,
  COUNT(*) AS participants,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.tracked_ticks') AS UNSIGNED)) AS tracked_ticks,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.points_sum') AS UNSIGNED))
    / NULLIF(SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.tracked_ticks') AS UNSIGNED)), 0) AS mean_remaining_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.sprint_ticks') AS UNSIGNED)) AS sprint_ticks,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.sprint_spent_points') AS UNSIGNED)) AS sprint_spent_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.jumps') AS UNSIGNED)) AS jumps,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.jump_spent_points') AS UNSIGNED)) AS jump_spent_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.dashes') AS UNSIGNED)) AS dashes,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.dash_spent_points') AS UNSIGNED)) AS dash_spent_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.dash_ticks') AS UNSIGNED)) AS dash_ticks,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.attacks_dodged') AS UNSIGNED)) AS attacks_dodged,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.moving_recovered_points') AS UNSIGNED)) AS moving_recovered_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.stationary_recovered_points') AS UNSIGNED)) AS stationary_recovered_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.movement.depletions') AS UNSIGNED)) AS depletions
FROM mr_stats_players p
JOIN mr_stats_matches m ON m.id=p.match_id
JOIN mr_stats_catalog c ON c.id=p.class_id
WHERE m.eligible_for_balance=1 AND JSON_VALUE(p.stamina_metrics, '$.movement.tracked_ticks') IS NOT NULL
GROUP BY c.code, m.mod_version, m.mod_stats_version, m.match_type, p.team;

CREATE OR REPLACE VIEW mr_stats_warden_stamina_balance AS
SELECT c.code, m.mod_version, m.mod_stats_version, m.match_type, p.team,
  COUNT(*) AS participants,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.tracked_ticks') AS UNSIGNED)) AS tracked_ticks,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.points_sum') AS UNSIGNED))
    / NULLIF(SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.tracked_ticks') AS UNSIGNED)), 0) AS mean_remaining_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.boost_ticks') AS UNSIGNED)) AS boost_ticks,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.spent_points') AS UNSIGNED)) AS spent_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.recovered_points') AS UNSIGNED)) AS recovered_points,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.recovery_delay_ticks') AS UNSIGNED)) AS recovery_delay_ticks,
  SUM(CAST(JSON_VALUE(p.stamina_metrics, '$.warden.depletions') AS UNSIGNED)) AS depletions
FROM mr_stats_players p
JOIN mr_stats_matches m ON m.id=p.match_id
JOIN mr_stats_catalog c ON c.id=p.class_id
WHERE m.eligible_for_balance=1 AND JSON_VALUE(p.stamina_metrics, '$.warden.tracked_ticks') IS NOT NULL
GROUP BY c.code, m.mod_version, m.mod_stats_version, m.match_type, p.team;

INSERT IGNORE INTO mr_stats_schema(version) VALUES (4);
