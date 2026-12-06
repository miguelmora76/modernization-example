package io.fusion.air.microservice.statemachine;

import io.fusion.air.microservice.adapters.repository.OrderRepository;
import io.fusion.air.microservice.adapters.repository.ReservationRepository;
import io.fusion.air.microservice.domain.entities.order.OrderEntity;
import io.fusion.air.microservice.domain.entities.reservation.ReservationEntity;
import io.fusion.air.microservice.domain.statemachine.order.OrderEvent;
import io.fusion.air.microservice.domain.statemachine.order.OrderState;
import io.fusion.air.microservice.domain.statemachine.reservation.ReservationEvent;
import io.fusion.air.microservice.domain.statemachine.reservation.ReservationState;
import io.fusion.air.microservice.utils.Utils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exhaustive probe of the state machines: for every persisted state and every event, force the entity into that
 * state, send the event through the REST API and record the resulting state, result and new history rows.
 * Recorded on spring-statemachine 4.0.2 before it was replaced. Re-record with -Dgolden.update=true.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.health.redis.enabled=false")
@AutoConfigureRestTestClient
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class StateMachineProbeGoldenTest {

    private static final String API = "/ms-cache/api/v1";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired private RestTestClient rest;
    @Autowired private OrderRepository orders;
    @Autowired private ReservationRepository reservations;
    @Autowired private TransactionTemplate tx;

    @Test
    void orderProbeMatchesGolden() throws Exception {
        StringBuilder out = new StringBuilder();
        for (long value : new long[]{85000, 150000}) {
            ObjectNode json = (ObjectNode) JSON.readTree(read("/order-new.json"));
            json.put("totalOrderValue", value);
            ((ObjectNode) json.get("orderItems").get(0)).put("price", value - 45000);
            String id = save(API + "/order/save", json, "orderId");
            for (OrderState s : OrderState.values()) {
                for (OrderEvent e : OrderEvent.values()) {
                    tx.executeWithoutResult(t -> {
                        OrderEntity o = orders.findByOrderId(Utils.getUUID(id)).orElseThrow();
                        o.resetOrderState();
                        o.setState(s);
                        orders.save(o);
                    });
                    int http = post(API + "/order/process/event/" + e.name() + "/customer/123/order/" + id);
                    JsonNode o = get(API + "/order/process/customer/123/order/" + id);
                    out.append("value=").append(value).append(' ').append(s).append(" + ").append(e)
                            .append(" [").append(http).append("] -> state=").append(o.path("orderState").asString())
                            .append(" result=").append(o.path("result").asString())
                            .append(" rows=").append(rows(o.path("orderHistory"), "sourceState", "targetState", "transitionEvent")).append('\n');
                }
            }
        }
        check("order-probe.txt", out.toString());
    }

    @Test
    void reservationProbeMatchesGolden() throws Exception {
        StringBuilder out = new StringBuilder();
        for (String variant : new String[]{"all", "flight", "none", "all-acked"}) {
            ObjectNode json = (ObjectNode) JSON.readTree(read("/reservation-new.json"));
            if (variant.equals("flight") || variant.equals("none")) { json.putArray("hotelReservationList"); json.putArray("rentalReservationList"); }
            if (variant.equals("none")) { json.putArray("flightReservationList"); }
            String id = save(API + "/reservation/save", json, "reservationId");
            for (ReservationState s : ReservationState.values()) {
                for (ReservationEvent e : ReservationEvent.values()) {
                    tx.executeWithoutResult(t -> {
                        ReservationEntity r = reservations.findByReservationId(Utils.getUUID(id)).orElseThrow();
                        r.resetState();
                        r.setState(s);
                        if (variant.equals("all-acked")) { r.acknowledgeRollbacks(); r.acknowledgeRollbacks(); r.acknowledgeRollbacks(); }
                        reservations.save(r);
                    });
                    int http = post(API + "/reservation/event/" + e.name() + "/customer/123/reservation/" + id);
                    JsonNode r = get(API + "/reservation/customer/123/reservation/" + id);
                    out.append(variant).append(' ').append(s).append(" + ").append(e)
                            .append(" [").append(http).append("] -> state=").append(r.path("reservationState").asString())
                            .append(" result=").append(r.path("result").asString())
                            .append(" rows=").append(rows(r.path("reservationHistory"), "sourceState", "targetState", "transitionEvent")).append('\n');
                }
            }
        }
        check("reservation-probe.txt", out.toString());
    }

    private String save(String path, ObjectNode body, String idField) {
        String saved = rest.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body.toString())
                .exchange().expectStatus().isOk().returnResult(String.class).getResponseBody();
        return JSON.readTree(saved).get("payload").get(0).get(idField).asString();
    }

    private int post(String path) {
        return rest.post().uri(path).exchange().returnResult(String.class).getStatus().value();
    }

    private JsonNode get(String path) {
        String body = rest.get().uri(path).exchange().returnResult(String.class).getResponseBody();
        return JSON.readTree(body).get("payload").get(0);
    }

    private static String rows(JsonNode history, String src, String dst, String ev) {
        List<String> r = new ArrayList<>();
        for (JsonNode h : history) {
            String notes = h.path("notes").isMissingNode() || h.path("notes").isNull() ? "" : (h.path("notes").isString() ? h.path("notes").asString() : h.path("notes").toString());
            r.add(h.path(src).asString() + ">" + h.path(dst).asString() + "@" + h.path(ev).asString()
                    + (notes.isEmpty() ? "" : "{" + notes.replaceAll("\\s+", "") + "}"));
        }
        return String.join(";", r);
    }

    private static String read(String name) throws Exception {
        try (var in = StateMachineProbeGoldenTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void check(String file, String actual) throws Exception {
        Path golden = Path.of("src/test/resources/golden", file);
        if (Boolean.getBoolean("golden.update") || !Files.exists(golden)) {
            Files.writeString(golden, actual);
            return;
        }
        assertThat(actual).isEqualTo(Files.readString(golden));
    }
}
