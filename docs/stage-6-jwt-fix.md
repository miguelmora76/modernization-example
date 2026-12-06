# Stage 6: JWT subject/issuer fix

`JsonWebToken.generateToken(userId, issuer, ...)` now applies its `userId` and `issuer` arguments. In the original code (JJWT 0.11.5), `setClaims()` replaced the builder's claims, so those arguments were silently dropped unless the claims map also carried `sub`/`iss`. Callers in `TokenManager`, `ServiceEventListener` and `TokenController` pass the issuer from configuration, which is also what the parser requires, so tokens they build now always carry matching `sub` and `iss`.

Rule: the arguments win over any `sub`/`iss` in the claims map. Pinned by `JsonWebTokenTest` (`subjectAndIssuerArgumentsAreApplied`, `argumentsOverrideConflictingClaims`).

This is a deliberate behaviour change: tokens that used to fail issuer validation (missing `iss`) now validate.
