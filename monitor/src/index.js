const express = require('express');
const config = require('./config');
const db = require('./db');
const { startCron, runChecks } = require('./checker');

const app = express();

// El monitor también tiene su propio /health (revisa que la BD responda)
app.get('/health', async (req, res) => {
  try {
    await db.pool.query('SELECT 1');
    res.json({ status: 'UP', db: 'UP' });
  } catch (err) {
    res.status(503).json({ status: 'DOWN', db: 'DOWN', error: err.message });
  }
});

// Fechas: acepta "2026-01-01" o ISO completo ("2026-01-01T10:00:00Z").
// Si "to" viene solo como día, se incluye ese día completo.
function parseDate(value, name, { endOfDay = false } = {}) {
  if (!value) return null;
  const dateOnly = /^\d{4}-\d{2}-\d{2}$/.test(value);
  const d = new Date(dateOnly ? `${value}T00:00:00Z` : value);
  if (Number.isNaN(d.getTime())) {
    const err = new Error(`"${name}" no es una fecha válida (usa YYYY-MM-DD o ISO 8601)`);
    err.status = 400;
    throw err;
  }
  if (dateOnly && endOfDay) d.setUTCDate(d.getUTCDate() + 1); // [from, to) exclusivo
  return d;
}

function parsePositiveInt(value, fallback, max) {
  const n = Number.parseInt(value, 10);
  if (!Number.isFinite(n) || n < 1) return fallback;
  return max ? Math.min(n, max) : n;
}

// Métricas: GET /metrics?from=2026-01-01&to=2026-03-31&target=<url>&page=1&pageSize=50
app.get('/metrics', async (req, res, next) => {
  try {
    const from = parseDate(req.query.from, 'from');
    const to = parseDate(req.query.to, 'to', { endOfDay: true });
    if (from && to && from >= to) {
      return res.status(400).json({ error: '"from" debe ser anterior a "to"' });
    }
    const page = parsePositiveInt(req.query.page, 1);
    const pageSize = parsePositiveInt(req.query.pageSize, 50, 500);
    const result = await db.getMetrics({ target: req.query.target, from, to, page, pageSize });
    res.json({
      filters: {
        target: req.query.target || null,
        from: from?.toISOString() ?? null,
        to: to?.toISOString() ?? null,
      },
      ...result,
    });
  } catch (err) {
    next(err);
  }
});

// Resumen: último estado y % uptime 24h por endpoint
app.get('/status', async (req, res, next) => {
  try {
    res.json({ intervalMs: config.intervalMs, targets: await db.summary() });
  } catch (err) {
    next(err);
  }
});

// Forzar un chequeo sin esperar al cron
app.post('/checks/run', async (req, res, next) => {
  try {
    await runChecks();
    res.json({ ok: true });
  } catch (err) {
    next(err);
  }
});

app.use((err, req, res, next) => {
  if (!err.status) console.error(err);
  res.status(err.status || 500).json({ error: err.message });
});

const timer = startCron();
const server = app.listen(config.port, () => {
  console.log(`monitor en :${config.port} | cada ${config.intervalMs} ms | targets: ${config.targets.join(', ')}`);
});

// Apagado limpio (docker compose down manda SIGTERM)
for (const sig of ['SIGTERM', 'SIGINT']) {
  process.on(sig, async () => {
    clearInterval(timer);
    server.close();
    await db.pool.end();
    process.exit(0);
  });
}
