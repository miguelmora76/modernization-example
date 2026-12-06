# Stage 2 – Spring Boot 2.7.2 → 3.5.16 (Java 17)

Target verified on Maven Central: 3.5.16 is the latest 3.5.x.

## Done by OpenRewrite (`UpgradeSpringBoot_3_5`, rewrite-maven-plugin 6.46.1 + rewrite-spring 6.37.1)
- `javax.*` → `jakarta.*` (~100 imports, 0 left)
- `antMatchers`/`authorizeRequests` → `requestMatchers`/`authorizeHttpRequests` (lambda DSL)
- `HttpStatus` → `HttpStatusCode` in exception-handler signatures, `CrudRepository` added where Spring Data 3 needs it
- property renames (`logging.file.*` → `logging.logback.rollingpolicy.*`, `spring.codec.*` → `spring.http.codecs.*`)
- springdoc 1.x → 2.x package/artifact moves, Sleuth → Micrometer Tracing dependency

## Fixed by hand (the recipe left these broken or wrong)
| Problem | Fix |
|---|---|
| `WebSecurityConfigurerAdapter` removed (recipe converted the body but kept the base class) | `SecurityFilterChain` + `WebSecurityCustomizer` beans |
| **Security 6 denies unmatched requests** (5.x allowed them) → every endpoint returned 403 | explicit `.anyRequest().permitAll()`, keeping behaviour identical; JWT is enforced by `AuthorizeRequestAspect` |
| `UUIDCharType` gone in Hibernate 6 | `@UuidGenerator` + `@JdbcTypeCode(SqlTypes.CHAR)` (2 entity base classes) |
| Same bean name `Reservation-Flight-Rollback-Required` declared 3× (latent bug; Boot 2.7 tolerated it, 3.5 refuses to start) | renamed to the Rental/Hotel names their methods imply |
| `com.jayway.jsonpath.internal.Utils` (accidental IDE import of a test-library internal) | `Objects.toString` |
| `Utils.createErrorResponse` took `HttpStatus` | widened to `HttpStatusCode`; `mesg` field unchanged for standard codes |
| Recipe chose mismatched versions (spring-kafka 3.0, micrometer-tracing 1.0, servlet-api 5.0, stray jaxws-rt) | imported `spring-boot-dependencies` BOM; removed explicit versions it manages |
| spring-statemachine 3.2.1 (Spring 5) | 4.0.2 (Spring 6) |

## pom clean-up
Removed: `spring-boot-starter-parent` as a dependency, `spring-boot`, spring-security core/web (starter brings them), `hibernate-core` pin, `spring-data-commons`, unused `embedded-redis`, `jaxb-api`, `jackson-jakarta-rs`, `jaxws-rt`, Spring Cloud BOM (nothing from Spring Cloud remained), and three repositories including a plain-`http://` one.

## Verification
- `baseline/verify.sh` on JDK 17: 5/5 tests, including the 76-endpoint OpenAPI surface check (springdoc 2.x exposes the same API).
- Manual: booted the jar, saved an order (UUID generation via Hibernate 6) and read it back with child items.

## Known follow-ups / not changed
- `RestClientService` carries two OpenRewrite TODOs: `setConnectTimeout` is removed in Spring Framework 7 (matters for Stage 3).
- WebSecurity "ignoring" warnings for `/static/**` etc., `spring.jpa.open-in-view` warning, explicit `H2Dialect` deprecation warning: left as is.
- JJWT 0.11.5 still works; the 0.12/0.13 API is a separate upgrade.
- Debezium 2.3.0 pinned by the project (not BOM-managed) compiles and boots, but was not exercised against a real connector.
- The filter-level allow-all is faithful to the original but worth a security review; the `apiPath + "/**"` rule only ever covered Swagger.
