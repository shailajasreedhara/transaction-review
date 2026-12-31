# Transaction review

Two reviewers open the same flagged purchase. One clears it while the other escalates it. Which decision is saved, and what happens if the audit worker is offline?

![Transaction review queue showing six fictional purchases and the decision form](queue.png)

This small full-stack application explores that problem with Java 21, Spring Boot, React, TypeScript and PostgreSQL. All six purchases are fictional. Clearing or escalating a case only changes its review status. No money moves.

## Run locally

With Docker Compose installed, run these commands from the repository root in a Bash shell.

```bash
export DB_PASSWORD="$(openssl rand -hex 24)"
docker compose up --build
```

Open [the queue](http://localhost:8080). Keep the same password when reusing the database volume. To start over, run `docker compose down -v` in this directory. This removes the demo database.

For a temporary H2 database, use JDK 21, Maven 3.9 and Node 22 instead. Start `mvn spring-boot:run` in the root and `cd ui && npm ci && npm run dev` in a second terminal. Open [the Vite client](http://localhost:5173). Restarting the API resets the in-memory data.

## Try a review

1. Search for Linden Market. The duplicate signal shows two equal charges 42 seconds apart.
2. Enter a reason such as “Only one receipt was found” and choose **Escalate**.
3. Look for the decision time and audit time. The worker runs every two seconds and the UI refreshes every four seconds.
4. To reproduce a stale submission, run this command twice against an open case. The first request returns 204 and the second returns 409.

```bash
curl -i http://localhost:8080/api/cases/1048/decision \
  -H 'Content-Type: application/json' \
  -d '{"outcome":"CLEARED","reason":"Device verified in the demo"}'
```

## Why a transactional outbox?

```mermaid
flowchart TD
  UI[React queue] -->|POST decision| API[Review API]
  API --> TX[One SQL transaction]
  TX --> Cases[(Case status)]
  TX --> Events[(Decision outbox)]
  Worker[Scheduled worker] -->|Lock pending rows| Events
  Worker -->|Copy and acknowledge together| History[(Audit entries)]
  Cases --> Read[GET /api/cases]
  History --> Read
  Read --> UI
```

The API conditionally updates an open row and inserts a decision in the same transaction. A competing update affects zero rows. The API distinguishes a missing case (404) from a closed case (409). Invalid outcomes and reasons outside 5–240 trimmed characters return 400.

The worker locks up to 25 pending rows with `SKIP LOCKED`. A failed batch rolls back and is eligible for the next poll. A unique case ID and a replay check prevent duplicate audit entries. This relies on the rule that a case closes once. Reopening cases would require a separate event ID and a version per case.

The API and worker share a process and database. This keeps the demo easy to run. A slow or permanently failing event can delay a batch. Before separating the worker, measure backlog age and add bounded retries with a failed-event queue.

## Tests and operations

- Run `mvn test` for competing decisions, event replay, input validation and rollback on an outbox insert failure. Each test uses its own case. Use a disposable database.
- Run `cd ui && npm ci && npm run build` for strict TypeScript checks and a production build.
- GitHub Actions runs verification with PostgreSQL 16 and builds the Docker image. The Docker build also tests the default H2 configuration.
- Check `/actuator/health/readiness` and `/actuator/health/liveness`. Inspect `review_audit_pending` and `http_server_requests_seconds_count` at `/actuator/prometheus`. If pending work grows while decisions still succeed, inspect worker exceptions and database locks before increasing concurrency.

## Deployment considerations

A possible AWS deployment would use an internal load balancer, ECS Fargate tasks, RDS PostgreSQL and credentials from Secrets Manager. This repository runs locally. It does not provision AWS resources.

The queue reads only the newest 100 cases and filters them in the browser. For larger queues, move filters and pagination to SQL and measure query latency before indexing. Before handling real data, add authenticated reviewer identities, role checks, restricted metrics access, data retention rules and independent tamper-resistant audit storage. The demo has no authentication. Keep it local and use fictional data only.
