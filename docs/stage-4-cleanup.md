# Stage 4 – Cleanup of Boot 4.2 follow-ups

| Change | Why |
|---|---|
| `RestTemplate` → `RestClient` (`RestClientService` is now a wrapper, `KafkaConnectSetup`, the unused bean in `ServiceBootStrap`) | `RestTemplate` is deprecated for removal in Spring Framework 7.1. `AppExternalServiceImpl` is unchanged. |
| `final` removed from `AbstractController` public methods | AOP (CGLIB) cannot proxy final methods; Spring 7 warns about it |
| Explicit `ForwardedHeaderFilter` bean removed; `server.forward-headers-strategy` → `server.request.header.forwarded.strategy` (+ `use-prefix=true`) | The old property is deprecated in 4.2 and the strategy already registers the filter. `use-prefix` keeps honouring `X-Forwarded-Prefix`, which 4.2 ignores by default. |
| Dead `HttpHeaders`/`HttpEntity` locals removed from the active Kafka Connect method | left over after the RestClient change |

## Defects from earlier stages found and fixed here
1. **`app.props.tmpl` was never updated.** `./compile` → `generateBuildNumber` regenerates `application.properties` from that template, so the next
   build would have reverted every property change from stages 2 and 3 (logging renames, `spring.jackson.use-jackson2-defaults`, …).
   The template now carries all of them.
2. **`logback-spring.xml` read the old logging property names.** The stage 2 recipe renamed them in `application.properties`, which silently broke
   the lookup (`LOG_FILE_MAX_HISTORY_IS_UNDEFINED` at startup). It was masked because the tracked root-level `application.properties` copy
   (made by `./compile`, loaded from the working directory) still had the old names. `logback-spring.xml` now uses the Boot names.
3. **Stale `application.properties` copies** at the repo root and in `src/docker/` still had `server.forward-headers-strategy`; setting both the old and
   new property fails startup. Re-synced exactly as `./compile` does (`cp`).

## Tests
11 green on JDK 25 (was 8): added `RestClientServiceTest` (GET/POST via `MockRestServiceServer`) and a test that the `ForwardedHeaderFilter` is registered.

## Not done / still open
- `KafkaConnectSetup` now has `KafkaConnectSetupTest` (4 tests against an in-JVM HTTP server standing in for Kafka Connect). That checks the RestClient calls and JSON payload only; Debezium itself is still untested against a real connector.
- Kafka `listConsumerGroups`/`ConsumerGroupListing` deprecation (4 warnings).
- spring-statemachine has no Spring 7 release; Debezium 2.3.0 and JJWT 0.11.5 are old.
