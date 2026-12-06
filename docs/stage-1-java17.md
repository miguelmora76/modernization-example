# Stage 1 – Java 8 → 17 (Spring Boot still 2.7.2)

| Change | Why |
|---|---|
| `java.version` 1.8 → 17; compiler plugin uses `<release>` instead of source/target | Compile against the real JDK 17 API, not just the language level |
| `-Xlint:removal` enabled | Surfaces APIs slated for deletion |
| `new Long("0")` → `Long.valueOf(0L)` | Deprecated for removal |
| `CPU.java` reflects over the public `com.sun.management` interfaces, not `OperatingSystemImpl` | Strong encapsulation (JEP 403) blocks `setAccessible` on JDK internals |

## The one real finding
The build and the original 4 tests passed immediately after the version bump, which would have hidden a defect:
`CPU` swallowed 26 `InaccessibleObjectException`s at startup and every OS/CPU metric silently returned 0.
`CPUTest` was added and was confirmed to fail on the old code and pass on the fix.

Known limit: `UnixOperatingSystemMXBean` metrics (file descriptors) exist only on Unix-like OSes; Windows still falls back to 0, as before.

## Verification
`baseline/verify.sh` on JDK 17: 5 tests green, no compiler warnings.
