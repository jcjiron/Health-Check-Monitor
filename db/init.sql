-- Una fila por cada vez que el cron le pegó a un endpoint
CREATE TABLE IF NOT EXISTS health_checks (
  id               BIGSERIAL PRIMARY KEY,
  target_url       TEXT        NOT NULL,
  checked_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  is_up            BOOLEAN     NOT NULL,
  status_code      INTEGER,          -- null si ni siquiera respondió
  response_time_ms INTEGER,
  error            TEXT              -- timeout, DNS, conexión rechazada, etc.
);

CREATE INDEX IF NOT EXISTS idx_health_checks_target_time
  ON health_checks (target_url, checked_at DESC);

-- Para consultas por rango de fechas sin filtrar por endpoint (GET /metrics?from=&to=)
CREATE INDEX IF NOT EXISTS idx_health_checks_time
  ON health_checks (checked_at DESC);
