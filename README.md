# Modernizing a Java 8 / Spring Boot 2.7 microservice to Java 25 / Spring Boot 4.2

A worked example of modernizing [arafkarsh/ms-springboot-272-java-8](https://github.com/arafkarsh/ms-springboot-272-java-8)
with AI assistance, in small verified steps. Every stage is a branch plus a tag, and each one was checked by tests
(characterization tests were written against the old behaviour first).

- **Start here:** [`MODERNIZATION.md`](MODERNIZATION.md): stage table, workflow, open risks.
- **Per-stage detail:** [`docs/`](docs/). **Baseline facts:** [`baseline/README.md`](baseline/README.md).
- **Branches:** `main` is the untouched original; `modernize/10-final` is the finished result (all stages merged).
- **Walk the history:** `git checkout stage-0-baseline`, then each tag in the table in order (`stage-9-debezium` was merged in last).
- **Verify any stage:** `./baseline/verify.sh` (pins JAVA_HOME via jenv to the stage's `.java-version`).

The code is Apache-2.0 and copyright Araf Karsh Hamid (see the license headers). This repository is an independent modernization
exercise and is not endorsed by the original author. Dependency versions reflect what was current on 2026-12-06.

- **Original project README:** [`docs/ORIGINAL-README.md`](docs/ORIGINAL-README.md) (unchanged, from `main`).
