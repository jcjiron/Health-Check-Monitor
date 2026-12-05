// Microservicio de ejemplo. Lo importante para la clase es GET /health.
const express = require('express');

const app = express();
const PORT = process.env.PORT || 3000;
const startedAt = Date.now();

// Interruptor para "tumbar" el servicio a propósito y ver cómo lo detecta el monitor
let healthy = true;

// Algún endpoint de negocio cualquiera
app.get('/api/saludo', (req, res) => {
  res.json({ mensaje: 'Hola desde demo-api' });
});

// ---- El endpoint de Health ----
// Convención: 200 = estoy bien, 503 = estoy vivo pero no puedo atender.
// En un servicio real aquí revisas tus dependencias (BD, cola, otro API...).
app.get('/health', (req, res) => {
  const body = {
    status: healthy ? 'UP' : 'DOWN',
    uptimeSeconds: Math.round((Date.now() - startedAt) / 1000),
    timestamp: new Date().toISOString(),
  };
  res.status(healthy ? 200 : 503).json(body);
});

// Para la demo: POST /toggle cambia entre sano y enfermo
app.post('/toggle', (req, res) => {
  healthy = !healthy;
  res.json({ healthy });
});

app.listen(PORT, () => console.log(`demo-api escuchando en :${PORT}`));
