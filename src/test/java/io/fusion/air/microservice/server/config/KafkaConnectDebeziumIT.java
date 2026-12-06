package io.fusion.air.microservice.server.config;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End to end: KafkaConnectSetup against a real Kafka Connect (Debezium 3.7.1) and Postgres.
 * Needs baseline/connect/docker-compose.yml running; enable with -Dconnect.it=true (see baseline/connect/verify-connect.sh).
 */
@EnabledIfSystemProperty(named = "connect.it", matches = "true")
class KafkaConnectDebeziumIT {

    private static final String TOPIC = "ms_cache_272.ms_schema.products_m";

    @Test
    void createsConnectorAndCapturesRowChanges() throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:postgresql://localhost:5433/ms_cache_272", "postgres", "pw");
             Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA IF NOT EXISTS ms_schema");
            s.execute("CREATE TABLE IF NOT EXISTS ms_schema.products_m (id int primary key, name text)");
            s.execute("DELETE FROM ms_schema.products_m");
            s.execute("INSERT INTO ms_schema.products_m VALUES (1, 'before-connector')");
        }

        KafkaConnectConfig cfg = Mockito.mock(KafkaConnectConfig.class);
        // host names as seen from inside the Connect container
        Mockito.when(cfg.getConnectUrl()).thenReturn("http://localhost:8083/connectors/");
        Mockito.when(cfg.getConnectClass()).thenReturn("io.debezium.connector.postgresql.PostgresConnector");
        Mockito.when(cfg.getConnectDBHost()).thenReturn("postgres");
        Mockito.when(cfg.getConnectDBPort()).thenReturn(5432);
        Mockito.when(cfg.getConnectDBUser()).thenReturn("postgres");
        Mockito.when(cfg.getConnectDBPassword()).thenReturn("pw");
        Mockito.when(cfg.getConnectDBName()).thenReturn("ms_cache_272");
        Mockito.when(cfg.getConnectDBServerName()).thenReturn("ms_cache");
        Mockito.when(cfg.getConnectDBTableList()).thenReturn("ms_schema.products_m");
        Mockito.when(cfg.getConnectTopicReplica()).thenReturn(1);
        Mockito.when(cfg.getConnectTopicPartition()).thenReturn(1);
        Mockito.when(cfg.getConnectTopicPrefix()).thenReturn("ms_cache_272");
        Mockito.when(cfg.getConnectSlotName()).thenReturn("ms_272_slot");
        KafkaConnectSetup setup = new KafkaConnectSetup();
        ReflectionTestUtils.setField(setup, "kafkaConnect", cfg);

        try {
            String created = setup.createPostgresConnectorForProduct();
            assertThat(created).contains("Connector created successfully");
            assertThat(setup.listAllConnectors()).contains("ms-272-products");

            RestClient http = RestClient.create();
            String state = "";
            for (int i = 0; i < 60 && !state.equals("RUNNING"); i++) {
                Thread.sleep(1000);
                String status = http.get().uri("http://localhost:8083/connectors/ms-272-products/status").retrieve().body(String.class);
                state = status.contains("\"tasks\":[{\"id\":0,\"state\":\"RUNNING\"") ? "RUNNING" : status;
            }
            assertThat(state).as("connector task state").isEqualTo("RUNNING");

            try (Connection c = DriverManager.getConnection("jdbc:postgresql://localhost:5433/ms_cache_272", "postgres", "pw");
                 Statement s = c.createStatement()) {
                s.execute("INSERT INTO ms_schema.products_m VALUES (2, 'after-connector')");
            }

            String all = "";
            try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.<String, Object>of(
                    ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "127.0.0.1:9094",
                    ConsumerConfig.GROUP_ID_CONFIG, "it-" + System.nanoTime(),
                    ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"), new StringDeserializer(), new StringDeserializer())) {
                consumer.subscribe(List.of(TOPIC));
                long end = System.currentTimeMillis() + 60_000;
                while (System.currentTimeMillis() < end && !(all.contains("before-connector") && all.contains("after-connector"))) {
                    for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                        all += r.value();
                    }
                }
            }
            assertThat(all).contains("before-connector").contains("after-connector");
        } finally {
            try { setup.deleteConnector("ms-272-products"); } catch (Exception ignored) { }
        }
        assertThat(setup.listAllConnectors()).doesNotContain("ms-272-products");
    }
}
