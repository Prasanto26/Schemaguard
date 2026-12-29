# SchemaGuard

SchemaGuard checks a database migration before it reaches production. The blueprint has
three stages: read the SQL and flag risky statements (static analysis), run the migration on a
temporary PostgreSQL and measure locks (simulation), and suggest safer SQL
(remediation).

## Architecture

```mermaid
flowchart TD
    UI[Dashboard or curl] --> API[MigrationAuditController]
    API --> S[AuditService]
    S --> P[Static SQL rules]
    S --> X[Sandbox: PostgreSQL 16, test data, traffic, lock telemetry]
    S --> DB[(Audit history)]
```

## Run

With Docker: `docker compose up --build`

For development: `mvn spring-boot:run` (Java 21, Maven, Docker Desktop)

Open http://localhost:8080

## API

```bash
curl -X POST http://localhost:8080/api/v1/migrations/audit \
  -H "Content-Type: application/json" \
  -d '{"migrationName":"V4.sql","migrationSql":"CREATE INDEX i ON orders(user_id);"}'

curl http://localhost:8080/api/v1/migrations/history
```

## Test

`mvn test` (Docker must be running)

## Limits

- No login. Run it only on your own machine.
- Test data does not support foreign keys or strict CHECK constraints.
- SET NOT NULL and ADD CONSTRAINT without NOT VALID are not flagged.
- Review suggested SQL before using it.

##Documentation

[Project document](docs/project-document.pdf)
