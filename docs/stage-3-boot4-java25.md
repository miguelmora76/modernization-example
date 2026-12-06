# Stage 3 – Java 25 and Spring Boot 4.2.0

Two commits: **3a** Java 17 → 25 on Boot 3.5.16 (isolates JDK problems), **3b** Boot 3.5.16 → 4.2.0.
Versions checked on Maven Central and against the Boot 4.0 migration guide + 4.1/4.2 release notes.

Resolved stack: Spring Framework 7.1.0, Security 7.2.0, Spring Kafka 4.2.0, Hibernate 7.4.15, Tomcat 11.0.27,
Jackson 3.1.8 (`tools.jackson`), Netty 4.2.20, H2 2.5.252, springdoc 3.2.1, spring-statemachine 4.0.2.

## Stage 3a – Java 25
Built and tested on a real JDK 25. Only change besides the version: Guava 31.1 → 33.8.0-jre.
**Process fix:** jenv switches only the `java` shim; Maven ran on its own JDK 23 in stages 0–2, so tests had not run on 17.
`baseline/verify.sh` now pins `JAVA_HOME` from `.java-version`; stages 0, 1 and 2 were re-verified on JDK 17 (4, 5, 5 tests green).

## Stage 3b – Boot 4.2.0

### Automated (OpenRewrite `UpgradeSpringBoot_4_0`, rewrite-spring 6.37.1) – then bumped to 4.2.0 by hand
- Jackson 2 → 3: `com.fasterxml.jackson` → `tools.jackson` (annotations stay), `JsonProcessingException` → `JacksonException`, `asText()` → `asString()`
- starter renames (`web` → `webmvc`, `aop` → `aspectj`, `web-services` → `webservices`, `kafka`, `restclient`), springdoc 3, package moves, `@Nullable` → JSpecify

### Fixed by hand
| Problem | Fix |
|---|---|
| **Request bodies rejected (400):** Jackson 3 fails on `null` for primitives; the old mapper allowed it. No original test sent a body. | `spring.jackson.use-jackson2-defaults=true`; removed the custom `ObjectMapper` bean (it no longer replaces Boot's mapper; the recipe had also dropped its `FAIL_ON_UNKNOWN_PROPERTIES=false`). Regression tests added. |
| `HttpHeaders` is no longer a `MultiValueMap` (`addIfAbsent`, `keySet`) | `containsHeader`+`add` helper, `headerNames()` |
| `HttpComponentsClientHttpRequestFactory.setConnectTimeout/ReadTimeout` removed | `ConnectionConfig` on the Apache connection manager |
| `new ResponseEntity<>(body, null, status)` ambiguous | dropped the `null` |
| Recipe guessed `JavaTimeModule` package; Jackson 3 has java.time built in | removed |
| `MultipartConfigFactory`, `ServletComponentScan` moved | new packages (looked up in the 4.2.0 jars) |
| Redis cache serializer `GenericJackson2JsonRedisSerializer` (deprecated, Jackson 2) | `GenericJacksonJsonRedisSerializer.builder().enableUnsafeDefaultTyping()` – same behaviour as before (class names stored in cached JSON) |
| Recipe added redundant per-starter versions and `jaxws-rt` again | removed; BOM manages versions |
| Tests: `TestRestTemplate` deprecated in 4.2 | `RestTestClient` + `@AutoConfigureRestTestClient` |

### Verification (JDK 25, 8 tests)
Health, 76-endpoint OpenAPI surface, public reads, 403 on secured endpoint, order save + read-back (Hibernate 7 UUIDs),
unknown JSON properties ignored, CPU metrics, Redis serializer round trip.
Manual run against real Kafka + Redis containers: order → credit check → event → `ORDER_COMPLETED/DELIVERED` through
the state machine (statemachine 4.0.2 works on Spring 7), Kafka publish, no errors in the app log.

## Known follow-ups (not done; flagged by the compiler or by me)
- **`RestTemplate` is deprecated for removal** (Spring 7.1) in 4 classes → migrate to `RestClient`. Same for `ForwardedHeaderFilter`, and Kafka `listConsumerGroups`/`ConsumerGroupListing`.
- **spring-statemachine has no release built for Spring 7** (latest 4.0.2 targets Spring 6). It works today; treat it as a risk.
- Debezium is still 2.3.0.Final (Central has 3.7.x) and JJWT 0.11.5 (0.13.0 exists); JJWT is why Jackson 2 is still on the classpath. Debezium was not exercised against a real connector.
- `enableUnsafeDefaultTyping()` mirrors the old behaviour but is a deserialization risk if Redis is ever untrusted; an allow-list would be safer. Nothing in this sample actually uses the Redis cache.
- `use-jackson2-defaults` keeps old lenient JSON behaviour; moving to Jackson 3 defaults needs a client compatibility check.
- AOP warns that `AbstractController`'s `final` methods can't be proxied; harmless today (only called internally), but worth removing `final`.
- Embedded Kafka logs noisy shutdown errors at the end of tests (teardown order); harmless.
