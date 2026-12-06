package io.fusion.air.microservice.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Golden-file characterization of endpoint security: for each protected endpoint and a set of token situations
 * (missing, malformed, expired, wrong issuer, wrong type, wrong role, missing/wrong TX token, valid) record the
 * HTTP status, error code and message. Recorded on the AOP-based AuthorizeRequestAspect before security moved
 * into the Spring Security filter chain. Re-record with -Dgolden.update=true only for an intended change.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.health.redis.enabled=false")
@AutoConfigureRestTestClient
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class EndpointSecurityGoldenTest {

    private static final String API = "/ms-cache/api/v1";
    private static final JsonMapper JSON = new JsonMapper();
    private static final Path GOLDEN = Path.of("src/test/resources/golden/endpoint-security.txt");
    private static final String ISSUER = "metarivu.com";

    @Autowired private RestTestClient rest;
    @Autowired private JsonWebToken jwt;
    @Autowired private io.fusion.air.microservice.server.config.ServiceConfiguration config;

    /** endpoint name -> {method, path} */
    private static final Map<String, String[]> ENDPOINTS = new LinkedHashMap<>();
    static {
        ENDPOINTS.put("user:/service/home", new String[]{"GET", "/service/home"});
        ENDPOINTS.put("admin:/config/env", new String[]{"GET", "/config/env"});
        ENDPOINTS.put("admin:/service/restart", new String[]{"POST", "/service/restart"});
        ENDPOINTS.put("user:/config/log", new String[]{"GET", "/config/log"});
        ENDPOINTS.put("user:/tokens/publickey", new String[]{"GET", "/tokens/publickey"});
        ENDPOINTS.put("refresh:/tokens/refresh", new String[]{"GET", "/tokens/refresh"});
        ENDPOINTS.put("payment:/payment/status/1", new String[]{"GET", "/payment/status/1"});
        ENDPOINTS.put("public:/config/map", new String[]{"GET", "/config/map"});
        ENDPOINTS.put("public:/service/live", new String[]{"GET", "/service/live"});
        ENDPOINTS.put("public:/order/all", new String[]{"GET", "/order/all"});
    }

    private String token(String type, String role, String subject, String issuer, long expiry) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("type", type);
        claims.put("rol", role);
        claims.put("aud", "generic");
        claims.put("jti", "id-" + System.nanoTime());
        return jwt.generateToken(subject, issuer, expiry, claims);
    }

    private String org() { return config.getServiceOrg(); }

    private Map<String, Supplier<Map<String, String>>> situations() {
        Map<String, Supplier<Map<String, String>>> s = new LinkedHashMap<>();
        String user = "jane.doe";
        s.put("no-headers", Map::of);
        s.put("authorization-not-bearer", () -> Map.of("Authorization", "Basic abc"));
        s.put("garbage-bearer", () -> Map.of("Authorization", "Bearer not.a.jwt", "TX-TOKEN", "Bearer not.a.jwt"));
        s.put("expired", () -> Map.of("Authorization", "Bearer " + token("auth", "User", user, org(), -60_000), "TX-TOKEN", "Bearer " + token("tx-users", "User", user, org(), 60_000)));
        s.put("wrong-issuer", () -> Map.of("Authorization", "Bearer " + token("auth", "User", user, "someone.else", 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "User", user, org(), 60_000)));
        s.put("auth-only-no-tx", () -> Map.of("Authorization", "Bearer " + token("auth", "User", user, org(), 60_000)));
        s.put("user-valid", () -> Map.of("Authorization", "Bearer " + token("auth", "User", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "User", user, org(), 60_000)));
        s.put("admin-valid", () -> Map.of("Authorization", "Bearer " + token("auth", "Admin", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "Admin", user, org(), 60_000)));
        s.put("other-role-valid", () -> Map.of("Authorization", "Bearer " + token("auth", "Auditor", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "Auditor", user, org(), 60_000)));
        s.put("refresh-type-in-authorization", () -> Map.of("Authorization", "Bearer " + token("refresh", "User", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "User", user, org(), 60_000)));
        s.put("no-type-claim", () -> {
            Map<String, Object> c = new HashMap<>(); c.put("rol", "User"); c.put("aud", "generic"); c.put("jti", "x");
            return Map.of("Authorization", "Bearer " + jwt.generateToken(user, org(), 60_000, c), "TX-TOKEN", "Bearer " + token("tx-users", "User", user, org(), 60_000));
        });
        s.put("refresh-header-valid", () -> Map.of("Refresh-Token", "Bearer " + token("refresh", "User", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "User", user, org(), 60_000)));
        s.put("refresh-header-auth-type", () -> Map.of("Refresh-Token", "Bearer " + token("auth", "User", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "User", user, org(), 60_000)));
        s.put("tx-wrong-type", () -> Map.of("Authorization", "Bearer " + token("auth", "User", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("auth", "User", user, org(), 60_000)));
        s.put("tx-other-subject", () -> Map.of("Authorization", "Bearer " + token("auth", "User", user, org(), 60_000), "TX-TOKEN", "Bearer " + token("tx-users", "User", "john.smith", org(), 60_000)));
        s.put("tx-not-bearer", () -> Map.of("Authorization", "Bearer " + token("auth", "User", user, org(), 60_000), "TX-TOKEN", "abc"));
        s.put("public-with-garbage-authorization", () -> Map.of("Authorization", "Bearer garbage"));
        return s;
    }

    @Test
    void endpointSecurityMatchesGolden() throws Exception {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String[]> ep : ENDPOINTS.entrySet()) {
            for (Map.Entry<String, Supplier<Map<String, String>>> sit : situations().entrySet()) {
                Map<String, String> headers = sit.getValue().get();
                var spec = rest.method(HttpMethod.valueOf(ep.getValue()[0])).uri(API + ep.getValue()[1]);
                headers.forEach(spec::header);
                var result = spec.exchange().returnResult(String.class);
                int status = result.getStatus().value();
                String body = result.getResponseBody();
                String code = "", msg = "";
                try {
                    JsonNode n = JSON.readTree(body);
                    code = n.path("code").asString("");
                    msg = n.path("msg").asString("");
                } catch (Exception ignored) { }
                if (status == 200 || status == 404) { code = ""; msg = ""; }   // success bodies are not interesting
                // The JWT library's own detail text (after "Error:") depends on the library and the clock; compare the rest.
                if (code.equals("13415") || code.equals("13417")) { msg = msg.replaceAll("(?s)(Error:).*", "$1"); }
                msg = msg.replaceAll("\\d+", "#");
                out.append(ep.getKey()).append(" | ").append(sit.getKey()).append(" -> HTTP ").append(status)
                        .append(" code=").append(code).append(" msg=").append(msg).append('\n');
            }
        }
        String actual = out.toString();
        if (Boolean.getBoolean("golden.update") || !Files.exists(GOLDEN)) {
            Files.writeString(GOLDEN, actual);
            return;
        }
        assertThat(actual).isEqualTo(Files.readString(GOLDEN));
    }
}
