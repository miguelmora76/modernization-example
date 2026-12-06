# Stage 0 – Baseline (Java 8 source level, Spring Boot 2.7.2)

Captured before any migration so every later stage can be checked against the same facts.

| Fact | Value |
|---|---|
| Build | compiles and packages on JDK 17 (source/target 1.8) |
| Runtime | boots in ~8 s with the `dev` profile (in-memory H2); **requires a Kafka broker at startup** |
| Redis | not needed to start; its health indicator reports DOWN if absent |
| API surface | 76 endpoints (+ actuator), recorded in `src/test/resources/expected-api-paths.txt`; full OpenAPI in `openapi-before.json` |
| Tests | was 1 (fully commented out); now 4 characterization tests in `ServiceBaselineTest` (embedded Kafka, no Docker) |

Behaviours pinned: actuator health UP, OpenAPI endpoint set identical, public GETs (`/order/all`, `/product/all/`, `/country/all/`) return 200, `/config/env` returns 403 without a token.

`docker-compose.yml` provides Kafka + Redis for manually running the app. `verify.sh` runs the full build + tests on the stage's JDK.

Not covered (known gaps): write paths (order/product creation), JWT token issuance (`/tokens/` returned 500 on probe, not investigated), Kafka listeners/streams behaviour, state machines.
