# Stage 5: dependency risks from stage 4

Tag `stage-5-deps`, branch `modernize/05-deps`. 25 tests on JDK 25 via `baseline/verify.sh`.

| Item | Result |
|---|---|
| spring-statemachine 4.0.2 | No newer release exists on Maven Central (checked 2026-12-06). No change; still an open risk. |
| Debezium 2.3.0.Final → 3.7.1.Final | Version bump only; compiles and tests pass. Only the connector class name is used by the app. Not tested against a real Kafka Connect. |
| JJWT 0.11.5 → 0.13.0 | `parserBuilder()` is gone: now `Jwts.parser().verifyWith(key)...parseSignedClaims()`. Builder `setX` → `x`. `getAudience()` is now a `Set`; `getAudienceFromToken` still returns a String. |
| Kafka `listConsumerGroups` | Replaced with `listGroups(ListGroupsOptions.forConsumerGroups())` / `GroupListing` (API checked with `javap` on kafka-clients 4.4.0). The 4 deprecation warnings are gone. |

## Method
A characterization test was written and run against the OLD API first (`JsonWebTokenTest` on JJWT 0.11.5, `KafkaConsumerServiceTest` on `listConsumerGroups`), then the upgrade was made and the same tests run again.

## Findings
- JJWT 0.11.5 `setClaims()` replaced the builder's claims, so `generateToken(userId, issuer, ...)` dropped subject and issuer unless the claims map carried them. 0.13 `claims()` adds instead. Behaviour was kept identical (the arguments are still not applied) and pinned by a test. This looks like an original bug; fixing it would be a behaviour change.
- `CryptoKeyGenerator.writeKeyFiles()` writes `File.getName()` into the working directory, ignoring the configured directory. The RS256 test cleans up after itself.
- The repo ships `publicKey.pem` with no private key, so `init(PUBLIC_KEY)` with default paths cannot sign.
