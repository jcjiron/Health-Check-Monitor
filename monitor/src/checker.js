const config = require('./config');
const { saveCheck } = require('./db');

// Le tira un GET a una URL y regresa el resultado (nunca lanza error)
async function checkOne(targetUrl) {
  const checkedAt = new Date();
  const start = performance.now();
  try {
    const res = await fetch(targetUrl, { signal: AbortSignal.timeout(config.timeoutMs) });
    return {
      targetUrl,
      checkedAt,
      isUp: res.ok, // 2xx = arriba
      statusCode: res.status,
      responseTimeMs: Math.round(performance.now() - start),
      error: res.ok ? null : `HTTP ${res.status}`,
    };
  } catch (err) {
    return {
      targetUrl,
      checkedAt,
      isUp: false,
      statusCode: null,
      responseTimeMs: Math.round(performance.now() - start),
      error: err.name === 'TimeoutError' ? `timeout (${config.timeoutMs} ms)` : err.cause?.code || err.message,
    };
  }
}

async function runChecks() {
  const results = await Promise.all(config.targets.map(checkOne));
  for (const r of results) {
    try {
      await saveCheck(r);
    } catch (err) {
      console.error('No se pudo guardar en BD:', err.message);
    }
    const icon = r.isUp ? '✅' : '❌';
    console.log(`${icon} ${r.targetUrl} -> ${r.statusCode ?? '-'} (${r.responseTimeMs} ms)${r.error ? ' ' + r.error : ''}`);
  }
}

// El "cron": corre una vez al arrancar y luego cada CHECK_INTERVAL_MS
function startCron() {
  let running = false;
  const tick = async () => {
    if (running) return; // si el anterior sigue corriendo, nos saltamos este
    running = true;
    try {
      await runChecks();
    } finally {
      running = false;
    }
  };
  tick();
  return setInterval(tick, config.intervalMs);
}

module.exports = { checkOne, runChecks, startCron };
