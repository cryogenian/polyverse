# Local development

## Run with Docker Compose

Use Docker with the Compose plugin. Run these commands from the repository root in PowerShell.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
$env:IMAGE_REVISION = git rev-parse HEAD
docker compose up --build -d
```

Check for status `UP` with `curl.exe --fail http://127.0.0.1:8080/actuator/health`. Change `WORLD_PORT` in `.env` to use a different host port. PostgreSQL is reachable on the Compose network at `postgres:5432`.

## Database and container metadata

On a fresh volume, PostgreSQL creates the `world` and `economy` databases with separate owners. The Kotlin service applies its Flyway migrations to `world` at startup. `docker compose down` followed by `docker compose up -d` reuses `postgres-data` and preserves both databases. `docker compose down -v` removes the volume and its data. Changing the passwords in `.env` only affects initialization on an empty volume. To change passwords on an existing volume, update the PostgreSQL roles as well.

```powershell
docker compose exec -T postgres psql -U postgres -d world -c 'SELECT version, description, success FROM flyway_schema_history;'
docker image inspect polyverse/world:dev --format '{{json .Config.Labels}}'
docker inspect (docker compose ps -q world) --format '{{json .Config.Labels}}'
```

Images carry `io.polyverse.role` and `org.opencontainers.image.revision`. The image revision defaults to `unknown` if `IMAGE_REVISION` is omitted. Containers carry `io.polyverse.deployment`, `io.polyverse.role`, and `io.polyverse.instance` for discovery. Give each deployment a distinct label when running multiple copies on the same Docker engine.

## Components

- [`services/world-kotlin-spring/`](../services/world-kotlin-spring/) stores worlds, farms, and tick results, and manages tick leases.
- [`services/tick-worker-go/`](../services/tick-worker-go/) claims ticks over HTTP and calculates grain production from snapshots.
- [`infra/postgres/`](../infra/postgres/) initializes the two databases and their owners.
- Planned services include `services/exchange-rust/`, `services/bot-go/`, and `services/orchestrator-go/`.
- Planned browser apps are `web/player-react-ts/` and `web/admin-react-effect-ts/`. Both use React, TypeScript, and Vite. The admin app uses Effect for its API layer.

## Try world ticks

Compose seeds Green Valley and River Plain. The service schedules the next tick three and seven seconds after each world's previous tick completes, respectively. The demo API assumes a trusted local environment.

```powershell
$worldId = '10000000-0000-0000-0000-000000000001'
$worldUrl = "http://127.0.0.1:8080/worlds/$worldId"
Invoke-RestMethod "$worldUrl/farms" -Method Post
Invoke-RestMethod $worldUrl
docker compose up -d --scale tick-worker=2
docker compose logs --tail 20 tick-worker
```

Each farm produces five grain per tick. A farm built after the current snapshot was taken starts producing on the next tick. Workers long-poll for up to 15 seconds, renew leases while processing, and submit results with their lease token. The lease lasts ten seconds by default. Set `TICK_LEASE_MS` to change it for a local experiment.

The Go unit tests run during the worker image build. The integration test uses a disposable Compose project and PostgreSQL volume. It checks concurrent claims, heartbeat renewal, long polling, lease reassignment, duplicate results, two Go workers, and persistence after recreation. Run it with PowerShell 7.

```powershell
docker compose --env-file .env.example build world tick-worker
pwsh -File scripts/test-world-ticks.ps1
```
