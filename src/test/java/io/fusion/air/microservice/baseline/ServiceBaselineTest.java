package io.fusion.air.microservice.baseline;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Characterization tests: pin the externally visible behaviour of the service so that every
 * migration stage (Java / Spring Boot upgrade) can be verified against the same expectations.
 *
 * Self-contained: Kafka is embedded, the database is in-memory H2 (dev profile), no Docker needed.
 * Expected values were captured from the original Java 8 / Spring Boot 2.7.2 build.
 */
// Redis is not provisioned for tests; its health indicator would turn the aggregate status DOWN.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.health.redis.enabled=false")
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class ServiceBaselineTest {

    private static final String API = "/ms-cache/api/v1";

    @Autowired
    private TestRestTemplate rest;

    @Test
    void contextLoadsAndHealthIsUp() {
        ResponseEntity<String> r = rest.getForEntity("/actuator/health", String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r.getBody()).contains("\"status\":\"UP\"");
    }

    /** The published OpenAPI document must expose exactly the endpoints recorded at baseline. */
    @Test
    void apiSurfaceUnchanged() throws Exception {
        ResponseEntity<String> r = rest.getForEntity(API, String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);

        Set<String> actual = new TreeSet<>();
        Iterator<Map.Entry<String, JsonNode>> paths = new ObjectMapper().readTree(r.getBody()).get("paths").fields();
        while (paths.hasNext()) {
            Map.Entry<String, JsonNode> p = paths.next();
            if (p.getKey().startsWith("/actuator")) continue;
            p.getValue().fieldNames().forEachRemaining(m -> actual.add(m.toUpperCase() + " " + p.getKey()));
        }
        assertThat(actual).containsExactlyInAnyOrderElementsOf(expectedEndpoints());
    }

    @Test
    void publicReadEndpointsRespondOk() {
        for (String path : new String[]{"/order/all", "/product/all/", "/country/all/"}) {
            assertThat(rest.getForEntity(API + path, String.class).getStatusCode())
                    .as(path).isEqualTo(HttpStatus.OK);
        }
    }

    @Test
    void securedConfigEndpointRejectsAnonymous() {
        assertThat(rest.getForEntity(API + "/config/env", String.class).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    private static Set<String> expectedEndpoints() throws Exception {
        try (InputStream in = ServiceBaselineTest.class.getResourceAsStream("/expected-api-paths.txt")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Set<String> s = new TreeSet<>();
            Arrays.stream(text.split("\n")).map(String::trim).filter(l -> !l.isEmpty()).forEach(s::add);
            return s;
        }
    }
}
