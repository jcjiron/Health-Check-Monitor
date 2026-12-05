const { Pool } = require('pg');
const config = require('./config');

const pool = new Pool({ connectionString: config.databaseUrl });

async function saveCheck(check) {
  await pool.query(
    `INSERT INTO health_checks (target_url, checked_at, is_up, status_code, response_time_ms, error)
     VALUES ($1, $2, $3, $4, $5, $6)`,
    [check.targetUrl, check.checkedAt, check.isUp, check.statusCode, check.responseTimeMs, check.error]
  );
}

async function listChecks({ limit = 50, target } = {}) {
  const params = [Math.min(Number(limit) || 50, 500)];
  let where = '';
  if (target) {
    params.push(target);
    where = 'WHERE target_url = $2';
  }
  const { rows } = await pool.query(
    `SELECT * FROM health_checks ${where} ORDER BY checked_at DESC LIMIT $1`,
    params
  );
  return rows;
}

// Último estado + % de disponibilidad en las últimas 24h, por endpoint
async function summary() {
  const { rows } = await pool.query(`
    SELECT DISTINCT ON (target_url)
      target_url,
      is_up        AS last_is_up,
      status_code  AS last_status_code,
      checked_at   AS last_checked_at,
      (SELECT ROUND(100.0 * AVG(CASE WHEN h2.is_up THEN 1 ELSE 0 END), 2)
         FROM health_checks h2
        WHERE h2.target_url = h.target_url
          AND h2.checked_at > now() - interval '24 hours') AS uptime_24h_pct
    FROM health_checks h
    ORDER BY target_url, checked_at DESC
  `);
  return rows;
}

module.exports = { pool, saveCheck, listChecks, summary };
