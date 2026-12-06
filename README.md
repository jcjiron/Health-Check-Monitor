# Health Check Monitor 🩺

Ejemplo de **cómo funciona el endpoint `/health` de un microservicio** y cómo un *monitor* lo vigila:

1. **`demo-api`**: un microservicio Express que expone `GET /health` (200 = UP, 503 = DOWN).
2. **`monitor`**: un servicio Node + Express con un **cron** que cada `CHECK_INTERVAL_MS` milisegundos le tira un `GET` a cada URL de `TARGETS` y **guarda en Postgres** la fecha y si estuvo activo.
3. **`db`**: Postgres con la tabla `health_checks`.
4. **`uptime-kuma`**: la herramienta open source que hace lo mismo "ya hecho", para comparar (ver abajo).

```
            cada N ms (GET)
 monitor ─────────────────────▶ demo-api /health          (dentro de Docker)
    │    ─────────────────────▶ https://lo-que-sea/health (afuera en el mundo)
    │
    └── INSERT ──▶ Postgres (health_checks)
```

> **En la nube esto ya existe como servicio administrado:**
> - **Azure:** Application Insights → *Availability tests*
> - **AWS:** Route 53 *health checks* / CloudWatch *Synthetics*
> - **Google Cloud:** Cloud Monitoring → *Uptime checks*

## Levantarlo

```bash
cp .env.example .env      # ajusta el intervalo y los targets
docker compose up --build
```

En los logs del monitor vas a ver algo así:

```
✅ http://demo-api:3000/health -> 200 (5 ms)
✅ https://httpbin.org/status/200 -> 200 (180 ms)
```

## Configuración (variables de entorno, en `.env`)

| Variable | Default | Qué hace |
|---|---|---|
| `CHECK_INTERVAL_MS` | `10000` | Cada cuántos ms corre el cron (mínimo 1000) |
| `REQUEST_TIMEOUT_MS` | `5000` | Si no responde en este tiempo, cuenta como caído |
| `TARGETS` | `http://demo-api:3000/health,https://httpbin.org/status/200` | URLs a vigilar, separadas por coma |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` / `POSTGRES_DB` | `health` | Credenciales de la BD |

> Desde el contenedor, otro servicio del compose se llama por su nombre (`http://demo-api:3000`), no por `localhost`.

## Endpoints

**demo-api** (`localhost:3000`)

| Método | Ruta | |
|---|---|---|
| GET | `/health` | `200 {"status":"UP"}` o `503 {"status":"DOWN"}` |
| POST | `/toggle` | Lo "enferma" / "cura" para la demo |

**monitor** (`localhost:4000`)

| Método | Ruta | |
|---|---|---|
| GET | `/status` | Último estado y % de uptime en 24 h por endpoint |
| GET | `/metrics?from=&to=&target=&page=&pageSize=` | Historial **paginado y por rango de fechas**, con resumen de uptime |
| POST | `/checks/run` | Fuerza un chequeo ya, sin esperar al cron |
| GET | `/health` | El health del propio monitor (revisa la BD) |

### `GET /metrics`: ¿estuvo activo de enero a marzo?

| Query param | Ejemplo | |
|---|---|---|
| `from` | `2026-01-01` | Desde (incluido). Acepta `YYYY-MM-DD` o ISO completo `2026-01-01T08:00:00Z` |
| `to` | `2026-03-31` | Hasta. Si es solo el día, **incluye el día completo** |
| `target` | `http://demo-api:3000/health` | Opcional: solo un endpoint |
| `page` | `1` | Página (empieza en 1) |
| `pageSize` | `50` | Registros por página (máx. 500) |

```bash
curl "localhost:4000/metrics?from=2026-01-01&to=2026-03-31&target=http://demo-api:3000/health&page=1&pageSize=20"
```

```jsonc
{
  "filters":    { "target": "http://demo-api:3000/health", "from": "2026-01-01T00:00:00.000Z", "to": "2026-04-01T00:00:00.000Z" },
  "pagination": { "page": 1, "pageSize": 20, "total": 2160, "totalPages": 108 },
  "summary": [   // ← calculado sobre TODO el rango, no solo la página: aquí está la respuesta
    {
      "target_url": "http://demo-api:3000/health",
      "total_checks": 2160, "up_checks": 1890, "down_checks": 270,
      "uptime_pct": 87.5, "avg_response_ms": 20,
      "first_check": "2026-01-01T00:00:00.000Z", "last_check": "2026-03-31T23:00:00.000Z",
      "last_down_at": "2026-03-31T20:00:00.000Z"
    }
  ],
  "data": [ /* los chequeos de esta página, más recientes primero */ ]
}
```

Las fechas se manejan en **UTC**. Fechas inválidas o `from >= to` regresan `400`.

## Probarlo paso a paso

```bash
curl localhost:3000/health                 # 1. Así se ve un health sano
curl localhost:4000/status                 # 2. El monitor ya lo está registrando
curl -X POST localhost:3000/toggle         # 3. Tumbamos el servicio...
curl -i localhost:3000/health              #    ...ahora responde 503
curl localhost:4000/status                 # 4. last_is_up=false y baja el uptime
docker compose stop demo-api               # 5. Ahora ni responde: error ENOTFOUND / ECONNREFUSED
docker compose start demo-api
curl "localhost:4000/metrics?from=2026-01-01&page=1&pageSize=5"   # 6. Historial paginado + uptime del rango
docker compose exec db psql -U health -c "select * from health_checks order by checked_at desc limit 10;"
```

Para pensar:

- ¿Qué diferencia hay entre **"no responde"** (timeout / conexión rechazada) y **"responde 503"**?
- **Liveness vs readiness**: "el proceso está vivo" vs "puedo atender tráfico (mi BD responde)".
- ¿Qué debería revisar un `/health` real? (BD, colas, APIs de las que depende…) ¿Y qué **no** (algo lento o caro)?
- ¿Por qué el `summary` se calcula en SQL sobre todo el rango y no sumando la página? ¿Y por qué hay índice en `checked_at`?
- ¿Qué pasa si el chequeo tarda más que el intervalo? (ver `running` en `monitor/src/checker.js`)
- ¿Cómo alertarías? (ej. 3 fallos seguidos → mandar un mensaje a Teams/Slack)

## Uptime Kuma (la versión "ya hecha")

Viene en el mismo `docker compose up`. Abre **http://localhost:3001**:

1. **Primera vez**: te pide elegir base de datos → **SQLite** (la embebida, sin configurar nada). Luego creas usuario y contraseña de admin.
2. **Add New Monitor** → tipo **HTTP(s)**:
   - URL: `http://demo-api:3000/health` (por nombre de servicio, igual que nuestro monitor)
   - Heartbeat Interval: `10` segundos
3. Haz `curl -X POST localhost:3000/toggle` y mira cómo Kuma lo marca en rojo, igual que nuestro `/status`.

Compáralo: pon lado a lado el dashboard de Kuma y `GET /metrics`. Lo que hicimos a mano (cron + GET + guardar en BD + % uptime) es exactamente lo que Kuma hace por dentro, más alertas (Teams, Slack, correo, Telegram…) y páginas de estado.

Sus datos se guardan en el volumen `kuma-data` (se borran con `docker compose down -v`). Si solo quieres Kuma: `docker compose up -d uptime-kuma`.

## Estructura

```
docker-compose.yml
.env.example
db/init.sql               ← tabla health_checks
demo-api/src/index.js     ← el microservicio con /health
monitor/src/
  config.js               ← lee las variables de entorno
  checker.js              ← el GET + el cron (setInterval)
  db.js                   ← INSERT y consultas
  index.js                ← API Express del monitor
```

---

## ¿Esto ya existe? Sí — así se hace en el mundo real

Hay **dos piezas** distintas y conviene separarlas:

**A) Exponer el `/health`** (lo hace cada microservicio):

| Stack | Herramienta |
|---|---|
| Spring Boot | **Spring Boot Actuator** → `/actuator/health` (con liveness/readiness) |
| Node / Express | `@godaddy/terminus`, `express-actuator`, o a mano como en `demo-api` |
| Django | `django-health-check` |
| Flask | `flask-healthz`, `healthcheck` |
| .NET | `AddHealthChecks()` / `MapHealthChecks("/health")` nativo de ASP.NET Core |

**B) Vigilarlo y guardar el historial** (lo que hace `monitor`):

| Opción | Notas |
|---|---|
| **Azure Application Insights → Availability tests** | Lo más directo en Azure: le pega a tu URL desde varias regiones, guarda historial y alerta |
| **Azure App Service → Health check** | Si el servicio está en App Service, saca instancias enfermas del balanceador |
| AWS: **Route 53 health checks** / **CloudWatch Synthetics** | Equivalente en AWS |
| GCP: **Cloud Monitoring uptime checks** | Equivalente en Google Cloud |
| **Kubernetes** liveness / readiness probes | Reinicia o saca de servicio al pod que falla (no guarda historial) |
| **Uptime Kuma** | Self-hosted, un solo contenedor Docker, con dashboard y alertas. Lo más parecido a este repo "ya hecho" (**incluido en el compose**) |
| **Gatus**, **Prometheus + Blackbox Exporter + Grafana** | Self-hosted, más orientados a métricas/SRE |
| **Spring Boot Admin** | Dashboard que lee los Actuator de tus servicios Spring |

> **Eureka** (Spring Cloud Netflix) es *service discovery*: los servicios se registran y mandan heartbeats para saber quién está vivo y a dónde rutear, pero no es un monitor de uptime con historial.
