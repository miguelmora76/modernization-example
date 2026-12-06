#!/usr/bin/env bash
# Starts Kafka + Postgres + Debezium Connect in Docker and runs KafkaConnectDebeziumIT against them.
set -euo pipefail
cd "$(dirname "$0")/../.."
docker compose -f baseline/connect/docker-compose.yml up -d
trap 'docker compose -f baseline/connect/docker-compose.yml down -v' EXIT
for i in $(seq 1 90); do
  curl -sf http://localhost:8083/connectors >/dev/null && break
  sleep 2
done
curl -sf http://localhost:8083/connector-plugins | grep -o 'PostgresConnector' | head -1
JAVA_HOME=$(jenv prefix "$(cat .java-version)") mvn -B -Dconnect.it=true -Dtest=KafkaConnectDebeziumIT test
