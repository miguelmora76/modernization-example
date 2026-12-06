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
 * Golden-file characterization of the reservation state machine, driven through the real REST API.
 * The golden file was recorded on spring-statemachine 4.0.2 BEFORE it was replaced, so the replacement
 * can be shown to produce the same persisted state, result and history for the same event sequences.
 * Re-record with -Dgolden.update=true (only when a behaviour change is intended).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.health.redis.enabled=false")
@AutoConfigureRestTestClient
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class ReservationStateMachineGoldenTest {

    private static final String API = "/ms-cache/api/v1/reservation";
    private static final JsonMapper JSON = new JsonMapper();
    private static final Path GOLDEN = Path.of("src/test/resources/golden/reservation-state-machine.txt");

    @Autowired
    private RestTestClient rest;

    private static final Map<String, String> SCENARIOS = new LinkedHashMap<>();
    static {
        // key = name|variant, variant: all (hotel+rental+flight), flight (flight only) or none (empty reservation)
        String book = "RESERVATION_VALIDATION_EVENT,RESERVATION_INIT_EVENT,HOTEL_BOOKING_REQUEST_EVENT,HOTEL_BOOKING_CONFIRMED_EVENT,HOTEL_BOOKING_COMPLETED_EVENT,"
                + "RENTAL_BOOKING_REQUEST_EVENT,RENTAL_BOOKING_CONFIRMED_EVENT,RENTAL_BOOKING_COMPLETED_EVENT,"
                + "FLIGHT_BOOKING_REQUEST_EVENT,FLIGHT_BOOKING_CONFIRMED_EVENT,FLIGHT_BOOKING_COMPLETED_EVENT,PAYMENT_REQUEST_EVENT";
        SCENARIOS.put("happy-all|all", book + ",PAYMENT_CONFIRMED_EVENT,SEND_INVOICE_EVENT,SEND_TRAVEL_DETAILS_EVENT,TRIP_CONFIRMED_EVENT");
        SCENARIOS.put("happy-flight-only|flight", "RESERVATION_VALIDATION_EVENT,RESERVATION_INIT_EVENT,HOTEL_BOOKING_REQUEST_EVENT,FLIGHT_BOOKING_REQUEST_EVENT,FLIGHT_BOOKING_CONFIRMED_EVENT,FLIGHT_BOOKING_COMPLETED_EVENT,PAYMENT_REQUEST_EVENT,PAYMENT_CONFIRMED_EVENT,SEND_INVOICE_EVENT,SEND_TRAVEL_DETAILS_EVENT,TRIP_CONFIRMED_EVENT");
        SCENARIOS.put("invalid-empty|none", "RESERVATION_VALIDATION_EVENT,RESERVATION_INIT_EVENT");
        SCENARIOS.put("hotel-declined|all", "RESERVATION_VALIDATION_EVENT,RESERVATION_INIT_EVENT,HOTEL_BOOKING_REQUEST_EVENT,HOTEL_BOOKING_DECLINED_EVENT");
        SCENARIOS.put("payment-declined-rollback|all", book + ",PAYMENT_DECLINED_EVENT,TRIP_CANCELLED_EVENT,START_ROLLBACK_EVENT,FLIGHT_ROLLBACK_EVENT,RENTAL_ROLLBACK_EVENT,HOTEL_ROLLBACK_EVENT,FLIGHT_ROLLBACK_ACK_EVENT,RENTAL_ROLLBACK_ACK_EVENT,HOTEL_ROLLBACK_ACK_EVENT,ROLLBACK_COMPLETE_EVENT");
        SCENARIOS.put("event-not-valid-in-state|all", "TRIP_CONFIRMED_EVENT,PAYMENT_CONFIRMED_EVENT,HOTEL_BOOKING_CONFIRMED_EVENT");
        SCENARIOS.put("repeat-event|all", "RESERVATION_VALIDATION_EVENT,RESERVATION_VALIDATION_EVENT,RESERVATION_INIT_EVENT,RESERVATION_INIT_EVENT");
        SCENARIOS.put("unknown-event|all", "NOT_AN_EVENT,RESERVATION_VALIDATION_EVENT");
    }

    @Test
    void orderStateMachineMatchesGolden() throws Exception {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> sc : SCENARIOS.entrySet()) {
            String[] key = sc.getKey().split("\\|");
            out.append("== ").append(key[0]).append(" (value ").append(key[1]).append(")\n");
            ObjectNode order = (ObjectNode) JSON.readTree(
                    new String(getClass().getResourceAsStream("/reservation-new.json").readAllBytes(), StandardCharsets.UTF_8));
            if (key[1].equals("flight") || key[1].equals("none")) { order.putArray("hotelReservationList"); order.putArray("rentalReservationList"); }
            if (key[1].equals("none")) { order.putArray("flightReservationList"); }
            String saved = rest.post().uri(API + "/save").contentType(MediaType.APPLICATION_JSON).body(order.toString())
                    .exchange().expectStatus().isOk().returnResult(String.class).getResponseBody();
            String orderId = JSON.readTree(saved).get("payload").get(0).get("reservationId").asString();
            rest.post().uri(API + "/reset/customer/123/reservation/" + orderId).exchange().expectStatus().isOk();
            out.append("start: ").append(summary(orderId, false)).append("\n");
            for (String event : sc.getValue().split(",")) {
                int status = rest.post().uri(API + "/event/" + event + "/customer/123/reservation/" + orderId)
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
        String body = rest.get().uri(API + "/customer/123/reservation/" + orderId).exchange()
                .returnResult(String.class).getResponseBody();
        JsonNode o = JSON.readTree(body).get("payload").get(0);
        StringBuilder sb = new StringBuilder();
        sb.append("state=").append(o.path("reservationState").asString()).append(" result=").append(o.path("result").asString());
        if (history) {
            sb.append("\n history:");
            for (JsonNode h : o.path("reservationHistory")) {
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
