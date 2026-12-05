// Toda la configuración sale de variables de entorno
const config = {
  port: Number(process.env.PORT || 4000),
  intervalMs: Number(process.env.CHECK_INTERVAL_MS || 10000),
  timeoutMs: Number(process.env.REQUEST_TIMEOUT_MS || 5000),
  targets: (process.env.TARGETS || '')
    .split(',')
    .map((t) => t.trim())
    .filter(Boolean),
  databaseUrl: process.env.DATABASE_URL,
};

if (!config.targets.length) throw new Error('Define TARGETS (URLs separadas por coma)');
if (!config.databaseUrl) throw new Error('Define DATABASE_URL');
if (!(config.intervalMs >= 1000)) throw new Error('CHECK_INTERVAL_MS debe ser >= 1000');

module.exports = config;
