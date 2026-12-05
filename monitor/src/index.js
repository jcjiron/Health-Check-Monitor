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

// Historial: GET /checks?limit=20&target=http://demo-api:3000/health
app.get('/checks', async (req, res, next) => {
  try {
    res.json(await db.listChecks(req.query));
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
  console.error(err);
  res.status(500).json({ error: err.message });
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
