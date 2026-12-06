# Stage 9: Debezium against real Kafka Connect and Postgres

`baseline/connect/verify-connect.sh` starts Kafka (apache/kafka 3.9.0), Postgres 16 (`wal_level=logical`) and `quay.io/debezium/connect:3.7.1.Final`, then runs `KafkaConnectDebeziumIT` (opt-in with `-Dconnect.it=true`, so the normal build is unchanged).

The test drives the real `KafkaConnectSetup`: creates the connector, waits for the task to be RUNNING, inserts a row, reads the Kafka topic `ms_cache_272.ms_schema.products_m` and asserts both the snapshot row and the streamed row arrived, then deletes the connector.

Result: passed on the first run, with the connector payload exactly as `KafkaConnectSetup` builds it. Not covered: the pgoutput publication/permissions of a production Postgres, schema evolution, and restart/offset behaviour. Postgres credentials in the test are throwaway (`pw`).
