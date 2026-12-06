package io.fusion.air.microservice.baseline;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.web.filter.ForwardedHeaderFilter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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
@AutoConfigureRestTestClient
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class ServiceBaselineTest {

    private static final String API = "/ms-cache/api/v1";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private RestTestClient rest;

    @Autowired
    private ApplicationContext context;

    private String get(String path, HttpStatus expected) {
        return rest.get().uri(path).exchange()
                .expectStatus().isEqualTo(expected)
                .returnResult(String.class).getResponseBody();
    }

    private String postJson(String path, String body, HttpStatus expected) {
        return rest.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body).exchange()
                .expectStatus().isEqualTo(expected)
                .returnResult(String.class).getResponseBody();
    }

    @Test
    void contextLoadsAndHealthIsUp() {
        assertThat(get("/actuator/health", HttpStatus.OK)).contains("\"status\":\"UP\"");
    }

    /** The published OpenAPI document must expose exactly the endpoints recorded at baseline. */
    @Test
    void apiSurfaceUnchanged() throws Exception {
        Set<String> actual = new TreeSet<>();
        JsonNode paths = JSON.readTree(get(API, HttpStatus.OK)).get("paths");
        paths.propertyNames().forEach(path -> {
            if (path.startsWith("/actuator")) return;
            paths.get(path).propertyNames().forEach(m -> actual.add(m.toUpperCase() + " " + path));
        });
        assertThat(actual).containsExactlyInAnyOrderElementsOf(expectedEndpoints());
    }

    @Test
    void publicReadEndpointsRespondOk() {
        for (String path : new String[]{"/order/all", "/product/all/", "/country/all/"}) {
            get(API + path, HttpStatus.OK);
        }
    }

    @Test
    void securedConfigEndpointRejectsAnonymous() {
        get(API + "/config/env", HttpStatus.FORBIDDEN);
    }

    /**
     * Request-body binding. Jackson 3 changed defaults (e.g. null for a primitive now fails), which
     * rejected payloads the Jackson 2 based service accepted; only a test that sends a body notices.
     */
    @Test
    void orderCanBeSavedAndReadBack() throws Exception {
        String saved = postJson(API + "/order/save", resource("/order-new.json"), HttpStatus.OK);
        assertThat(saved).contains("Order Saved!");
        String uuid = JSON.readTree(saved).get("payload").get(0).get("uuid").asString();
        assertThat(uuid).hasSize(36);
        assertThat(get(API + "/order/all", HttpStatus.OK)).contains(uuid);
    }

    @Test
    void unknownJsonPropertiesAreIgnored() throws Exception {
        ObjectNode order = (ObjectNode) JSON.readTree(resource("/order-new.json"));
        order.put("someFieldTheServerDoesNotKnow", "x");
        postJson(API + "/order/save", order.toString(), HttpStatus.OK);
    }

    /** Proxy headers (X-Forwarded-*) must still be honoured; now enabled by property, not by a hand-made bean. */
    @Test
    void forwardedHeaderFilterIsRegistered() {
        assertThat(context.getBeansOfType(FilterRegistrationBean.class).values())
                .anyMatch(r -> r.getFilter() instanceof ForwardedHeaderFilter);
    }

    private static String resource(String name) throws Exception {
        try (InputStream in = ServiceBaselineTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Set<String> expectedEndpoints() throws Exception {
        Set<String> s = new TreeSet<>();
        Arrays.stream(resource("/expected-api-paths.txt").split("\n")).map(String::trim)
                .filter(l -> !l.isEmpty()).forEach(s::add);
        return s;
    }
}
