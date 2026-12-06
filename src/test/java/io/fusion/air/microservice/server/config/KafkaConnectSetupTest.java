package io.fusion.air.microservice.server.config;

import com.sun.net.httpserver.HttpServer;
import io.fusion.air.microservice.domain.exceptions.MessagingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * KafkaConnectSetup moved from RestTemplate to RestClient in Stage 4 and had no test.
 * It builds its own RestClient, so these tests run it against a real in-JVM HTTP server standing in for Kafka Connect.
 * This does NOT prove Debezium accepts the payload: that needs a real Kafka Connect + Postgres.
 */
class KafkaConnectSetupTest {

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private KafkaConnectSetup setup;
    private String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/connectors/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(ex.getRequestMethod() + " " + ex.getRequestURI().getPath() + " " + body);
            String path = ex.getRequestURI().getPath();
            int status = path.endsWith("/missing") ? 404 : ex.getRequestMethod().equals("POST") ? 201 : 200;
            byte[] out = switch (ex.getRequestMethod()) {
                case "GET" -> "[\"a\",\"b\"]".getBytes(StandardCharsets.UTF_8);
                case "POST" -> "{\"name\":\"ms-272-products\"}".getBytes(StandardCharsets.UTF_8);
                default -> new byte[0];
            };
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
            if (out.length > 0) ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/connectors/";

        KafkaConnectConfig config = Mockito.mock(KafkaConnectConfig.class);
        Mockito.when(config.getConnectUrl()).thenReturn(base);
        Mockito.when(config.getConnectClass()).thenReturn("io.debezium.connector.postgresql.PostgresConnector");
        setup = new KafkaConnectSetup();
        ReflectionTestUtils.setField(setup, "kafkaConnect", config);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void listAllConnectorsParsesJsonArray() {
        assertThat(setup.listAllConnectors()).containsExactly("a", "b");
    }

    @Test
    void createConnectorPostsJsonPayload() {
        String result = setup.createPostgresConnectorForProduct();
        assertThat(result).contains("Connector created successfully");
        assertThat(requests).singleElement().satisfies(r -> {
            assertThat(r).startsWith("POST /connectors/ ");
            assertThat(r).contains("\"name\":\"ms-272-products\"")
                    .contains("\"connector.class\":\"io.debezium.connector.postgresql.PostgresConnector\"")
                    .contains("\"plugin.name\":\"pgoutput\"");
        });
    }

    @Test
    void deleteConnectorSucceeds() {
        assertThat(setup.deleteConnector("ok")).contains("deleted successfully");
        assertThat(requests).containsExactly("DELETE /connectors/ok ");
    }

    @Test
    void deleteMissingConnectorThrowsMessagingException() {
        assertThatThrownBy(() -> setup.deleteConnector("missing"))
                .isInstanceOf(MessagingException.class)
                .hasMessageContaining("missing");
    }
}
