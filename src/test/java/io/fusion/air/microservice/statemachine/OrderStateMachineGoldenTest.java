package io.fusion.air.microservice.statemachine;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Golden-file characterization of the order state machine, driven through the real REST API.
 * The golden file was recorded on spring-statemachine 4.0.2 BEFORE it was replaced, so the replacement
 * can be shown to produce the same persisted state, result and history for the same event sequences.
 * Re-record with -Dgolden.update=true (only when a behaviour change is intended).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.health.redis.enabled=false")
@AutoConfigureRestTestClient
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class OrderStateMachineGoldenTest {

    private static final String API = "/ms-cache/api/v1/order";
    private static final JsonMapper JSON = new JsonMapper();
    private static final Path GOLDEN = Path.of("src/test/resources/golden/order-state-machine.txt");

    @Autowired
    private RestTestClient rest;

    private static final Map<String, String> SCENARIOS = new LinkedHashMap<>();
    static {
        // value 85000: below the 100000 credit-check threshold
        SCENARIOS.put("happy-low-value|85000", "CREDIT_CHECKING_EVENT,PAYMENT_APPROVED_EVENT,PACKAGE_FORK_EVENT,ORDER_IN_TRANSIT_EVENT,SEND_FOR_DELIVERY_EVENT,ORDER_DELIVERED_EVENT");
        SCENARIOS.put("happy-high-value|150000", "CREDIT_CHECKING_EVENT,CREDIT_APPROVED_EVENT,PAYMENT_INIT_EVENT,PAYMENT_APPROVED_EVENT,PACKAGE_FORK_EVENT,ORDER_IN_TRANSIT_EVENT,SEND_FOR_DELIVERY_EVENT,ORDER_DELIVERED_EVENT");
        SCENARIOS.put("credit-declined|150000", "CREDIT_CHECKING_EVENT,CREDIT_DECLINED_EVENT,ORDER_CANCELLED_EVENT");
        SCENARIOS.put("payment-declined|85000", "CREDIT_CHECKING_EVENT,PAYMENT_DECLINED_EVENT,ORDER_CANCELLED_EVENT");
        SCENARIOS.put("returned|85000", "CREDIT_CHECKING_EVENT,PAYMENT_APPROVED_EVENT,PACKAGE_FORK_EVENT,ORDER_IN_TRANSIT_EVENT,SEND_FOR_DELIVERY_EVENT,ORDER_RETURNED_EVENT");
        SCENARIOS.put("cancelled-at-destination|85000", "CREDIT_CHECKING_EVENT,PAYMENT_APPROVED_EVENT,PACKAGE_FORK_EVENT,ORDER_IN_TRANSIT_EVENT,SEND_FOR_DELIVERY_EVENT,ORDER_CANCELLED_EVENT");
        SCENARIOS.put("stepwise-fork|85000", "CREDIT_CHECKING_EVENT,PAYMENT_APPROVED_EVENT,PACKAGE_FORK_EVENT,PACKAGE_EVENT,ORDER_SEND_BILL_EVENT,ORDER_SHIPPED_EVENT");
        SCENARIOS.put("event-not-valid-in-state|85000", "ORDER_DELIVERED_EVENT,PAYMENT_APPROVED_EVENT,SEND_FOR_DELIVERY_EVENT");
        SCENARIOS.put("repeat-event|85000", "CREDIT_CHECKING_EVENT,CREDIT_CHECKING_EVENT,PAYMENT_APPROVED_EVENT,PAYMENT_APPROVED_EVENT");
        SCENARIOS.put("unknown-event|85000", "NOT_AN_EVENT,CREDIT_CHECKING_EVENT");
    }

    @Test
    void orderStateMachineMatchesGolden() throws Exception {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> sc : SCENARIOS.entrySet()) {
            String[] key = sc.getKey().split("\\|");
            out.append("== ").append(key[0]).append(" (value ").append(key[1]).append(")\n");
            ObjectNode order = (ObjectNode) JSON.readTree(
                    new String(getClass().getResourceAsStream("/order-new.json").readAllBytes(), StandardCharsets.UTF_8));
            // the guard reads the computed total, which comes from the item prices (40000 + 45000 = 85000)
            long value = Long.parseLong(key[1]);
            order.put("totalOrderValue", value);
            ((ObjectNode) order.get("orderItems").get(0)).put("price", value - 45000);
            String saved = rest.post().uri(API + "/save").contentType(MediaType.APPLICATION_JSON).body(order.toString())
                    .exchange().expectStatus().isOk().returnResult(String.class).getResponseBody();
            String orderId = JSON.readTree(saved).get("payload").get(0).get("orderId").asString();
            rest.post().uri(API + "/process/reset/customer/123/order/" + orderId).exchange().expectStatus().isOk();
            out.append("start: ").append(summary(orderId, false)).append("\n");
            for (String event : sc.getValue().split(",")) {
                int status = rest.post().uri(API + "/process/event/" + event + "/customer/123/order/" + orderId)
                        .exchange().returnResult(String.class).getStatus().value();
                out.append("-> ").append(event).append(" [HTTP ").append(status).append("] ")
                        .append(summary(orderId, false)).append("\n");
            }
            out.append(summary(orderId, true)).append("\n");
        }
        String actual = out.toString();
        if (Boolean.getBoolean("golden.update") || !Files.exists(GOLDEN)) {
            Files.writeString(GOLDEN, actual);
            return;
        }
        assertThat(actual).isEqualTo(Files.readString(GOLDEN));
    }

    /** State + result, and with history=true the full transition list (no ids, times or versions). */
    private String summary(String orderId, boolean history) throws Exception {
        String body = rest.get().uri(API + "/process/customer/123/order/" + orderId).exchange()
                .returnResult(String.class).getResponseBody();
        JsonNode o = JSON.readTree(body).get("payload").get(0);
        StringBuilder sb = new StringBuilder();
        sb.append("state=").append(o.path("orderState").asString()).append(" result=").append(o.path("result").asString());
        if (history) {
            sb.append("\n history:");
            for (JsonNode h : o.path("orderHistory")) {
                sb.append("\n   ").append(h.path("sourceState").asString()).append(" -> ").append(h.path("targetState").asString())
                        .append(" on ").append(h.path("transitionEvent").asString())
                        .append(notes(h.path("notes")));
            }
        }
        return sb.toString();
    }

    private static String notes(JsonNode n) {
        if (n.isMissingNode() || n.isNull()) return "";
        String text = n.isString() ? n.asString() : n.toString();
        return text.isEmpty() ? "" : " notes=" + text;
    }
}
