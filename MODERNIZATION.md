# Modernization walkthrough: Java 8 / Spring Boot 2.7 → Java 25 / Spring Boot 4.2

An AI-assisted, staged upgrade of [arafkarsh/ms-springboot-272-java-8](https://github.com/arafkarsh/ms-springboot-272-java-8)
(Apache-2.0, original author Araf Karsh Hamid). `main` is the untouched original; each stage is a branch and a tag that builds on the previous one,
so `git diff stage-1-java17 stage-2-boot3` shows exactly one hop.

## The stages

| Stage | Tag | From → To | Tests | What it shows |
|---|---|---|---|---|
| 0 | `stage-0-baseline` | original | 4 | Safety net first: the repo had one test, fully commented out. Add characterization tests, record the API surface (76 endpoints). |
| 1 | `stage-1-java17` | Java 8 → 17 | 5 | The version bump alone passes. The log showed JDK internals blocked by encapsulation and every CPU metric silently 0. |
| 2 | `stage-2-boot3` | Boot 2.7.2 → 3.5.16 | 5 | OpenRewrite does `javax`→`jakarta`, then hand fixes: Security 6 denies unmatched requests, Hibernate 6 UUIDs, a duplicate bean name. |
| 3a | `stage-3a-java25` | Java 17 → 25 | 5 | JDK change isolated from the framework change. |
| 3b | `stage-3b-boot4` | Boot 3.5.16 → 4.2.0 | 8 | Spring Framework 7.1, Jackson 3 (`tools.jackson`), Hibernate 7.4. Request bodies started failing; only a new test saw it. |
| 4 | `stage-4-cleanup` | follow-ups | 11 | `RestTemplate` → `RestClient`, forwarded-header properties, and defects from earlier stages found by running the real jar. |
| 5 | `stage-5-deps` | dependency risks | 25 | Debezium 3.7.1, JJWT 0.13.0, Kafka `listGroups`; tests written against the old behaviour first. |
| 6 | `stage-6-jwt-fix` | bug fix | 26 | `generateToken` now applies its subject/issuer arguments. |
| 7 | `stage-7-statemachine` | remove library | 30 | spring-statemachine replaced by plain code (`OrderFlow`, `ReservationFlow`), proven against ~7,000 recorded state/event combinations. |
| 8 | `stage-8-security` | security in the chain | 31 | JWT checks moved from an AOP aspect into the Spring Security filter chain; 176 recorded endpoint/token cases unchanged. |
| 9 | `stage-9-debezium` | verification | 26 + 1 opt-in | Real Kafka Connect + Debezium + Postgres integration test. |

Per-stage detail is in [`docs/`](docs/); the baseline facts are in [`baseline/README.md`](baseline/README.md).

## The workflow

1. **Baseline before touching anything.** Boot the app, record behaviour, write tests that pin it. Everything later is judged against that.
2. **One hop per branch; the JDK and the framework change in separate commits** so a failure has one suspect.
3. **Let a recipe do the mechanical part** (OpenRewrite: `UpgradeSpringBoot_3_5`, `UpgradeSpringBoot_4_0`) and review its diff critically.
   It handled hundreds of edits well, and was also wrong in specific places (see below).
4. **Read the current migration guides**, not memory: Boot 4.2 post-dates much of what a model knows; versions were checked on Maven Central.
5. **Verify beyond "green":** read the log for swallowed errors, boot the real jar against real Kafka/Redis, exercise write paths.
6. **Turn every surprise into a test** (CPU metrics, request-body binding, Redis serializer, forwarded-header filter).

`baseline/verify.sh` runs the build and tests on the JDK in `.java-version` (it pins Maven's `JAVA_HOME`; see "Mistakes" below).

## What the AI got right, and what needed a human eye

Found because something was *run*, not because it compiled:

- Java 17: CPU/OS metrics silently 0 (reflection into JDK internals).
- Boot 3: every endpoint returned 403: Spring Security 6 denies requests no rule matches; the original relied on the old allow-by-default.
- Boot 3: app refused to start: one bean name declared three times (copy-paste bug that Boot 2.7 tolerated).
- Boot 4: valid request bodies rejected with 400, because Jackson 3 fails on `null` for primitives.
- Boot 4 cleanup: a property template (`app.props.tmpl`) that would have reverted all property changes on the next build, and a `logback-spring.xml`
  reading renamed properties, hidden by a stale copy of `application.properties` in the working directory.

Recipe output that was wrong or incomplete: half-converted security config; version choices that didn't match the Boot BOM
(spring-kafka 3.0, servlet-api 5.0, a stray `jaxws-rt`); a guessed `JavaTimeModule` package that doesn't exist in Jackson 3; a dropped
`FAIL_ON_UNKNOWN_PROPERTIES=false`.

## Mistakes made along the way (kept visible on purpose)

- **Maven ran on JDK 23 for stages 0–2.** jenv switches only the `java` shim, so tests had not actually run on 17. Found at stage 3, fixed in `verify.sh`,
  and stages 0–2 were re-verified on a real JDK 17 (all green).
- A claim that the Redis cache round-tripped in a manual run was wrong: the sample never uses the Redis cache. A unit test now covers the serializer.

## Open risks

- **spring-statemachine** is gone (stage 7): the order and reservation life cycles are plain code (`OrderFlow`, `ReservationFlow`) that reproduce the library's recorded behaviour exactly, quirks included (see `docs/stage-7-statemachine.md`). The quirks are now explicit and can be removed deliberately in a later step.
- **Debezium 3.7.1.Final**: the app's jar is only a compile dependency; the connector runs inside Kafka Connect. Stage 9 ran `KafkaConnectSetup` against a real Debezium 3.7.1 Connect + Postgres 16 in Docker (`baseline/connect/verify-connect.sh`): connector created, task RUNNING, snapshot and streamed rows reached Kafka, connector deleted. Keep the bundled version equal to the one deployed in Connect.
- **JJWT 0.13.0** still pulls Jackson 2 (`com.fasterxml.jackson.core`) onto the classpath next to Jackson 3. The old quirk where `generateToken` ignored its subject/issuer arguments was fixed in stage 6.
- The Redis cache serializer uses unrestricted default typing (same as before); use an allow-list if Redis is ever untrusted.
- `spring.jackson.use-jackson2-defaults=true` preserves old lenient JSON handling; moving to Jackson 3 defaults needs a client compatibility check.
- Security: JWT checks now run in the Spring Security filter chain (stage 8, `JwtAuthorizationFilter`); unlisted paths are public, as in the original, and CSRF is still disabled. Worth a security review.
- Coverage is characterization-level: write paths beyond orders, Kafka listeners/streams and multi-event state-machine sequences inside one call aren't covered.

## Reproduce

```bash
brew install openjdk@17 openjdk@25   # then register with jenv
git checkout stage-4-cleanup && baseline/verify.sh          # build + tests on JDK 25
docker compose -f baseline/docker-compose.yml up -d            # Kafka + Redis, to run the jar
java -jar target/ms-cache-service-0.5.10-spring-boot.jar       # http://localhost:9090/ms-cache/api/v1
```
