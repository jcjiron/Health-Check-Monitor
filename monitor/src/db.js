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

// Métricas paginadas, filtrables por rango de fechas y por endpoint.
// filters = { target, from: Date|null, to: Date|null, page, pageSize }
async function getMetrics({ target, from, to, page, pageSize }) {
  const conds = [];
  const params = [];
  if (target) { params.push(target); conds.push(`target_url = $${params.length}`); }
  if (from)   { params.push(from);   conds.push(`checked_at >= $${params.length}`); }
  if (to)     { params.push(to);     conds.push(`checked_at <  $${params.length}`); }
  const where = conds.length ? `WHERE ${conds.join(' AND ')}` : '';

  // Resumen del rango completo (no solo de la página), por endpoint
  const summaryQ = pool.query(
    `SELECT target_url,
            COUNT(*)::int                                   AS total_checks,
            COUNT(*) FILTER (WHERE is_up)::int              AS up_checks,
            COUNT(*) FILTER (WHERE NOT is_up)::int          AS down_checks,
            ROUND(100.0 * AVG(CASE WHEN is_up THEN 1 ELSE 0 END), 2)::float AS uptime_pct,
            ROUND(AVG(response_time_ms))::int               AS avg_response_ms,
            MIN(checked_at)                                 AS first_check,
            MAX(checked_at)                                 AS last_check,
            MAX(checked_at) FILTER (WHERE NOT is_up)        AS last_down_at
       FROM health_checks ${where}
      GROUP BY target_url
      ORDER BY target_url`,
    params
  );

  // La página pedida (más recientes primero)
  const offset = (page - 1) * pageSize;
  const dataQ = pool.query(
    `SELECT * FROM health_checks ${where}
      ORDER BY checked_at DESC, id DESC
      LIMIT $${params.length + 1} OFFSET $${params.length + 2}`,
    [...params, pageSize, offset]
  );

  const [summary, data] = await Promise.all([summaryQ, dataQ]);
  const total = summary.rows.reduce((n, r) => n + r.total_checks, 0);
  return {
    pagination: { page, pageSize, total, totalPages: Math.ceil(total / pageSize) },
    summary: summary.rows,
    data: data.rows,
  };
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

module.exports = { pool, saveCheck, getMetrics, summary };
