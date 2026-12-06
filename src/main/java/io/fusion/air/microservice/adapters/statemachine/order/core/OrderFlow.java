package io.fusion.air.microservice.adapters.statemachine.order.core;

import io.fusion.air.microservice.domain.statemachine.order.OrderEvent;
import io.fusion.air.microservice.domain.statemachine.order.OrderNotes;
import io.fusion.air.microservice.domain.statemachine.order.OrderState;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static io.fusion.air.microservice.domain.statemachine.order.OrderEvent.*;
import static io.fusion.air.microservice.domain.statemachine.order.OrderState.*;

/**
 * The order life cycle as plain code (it replaces spring-statemachine).
 *
 * It is a pure function of (persisted state, event, credit-check-required): no Spring, no database.
 * It returns the states that were entered, in order, each with the event recorded in the history for it.
 * The rules reproduce what the library did, which is pinned by the golden files under src/test/resources/golden:
 * <ul>
 *   <li>The payment, packing and shipping states are nested under ORDER_RECEIVED, so CREDIT_CHECKING_EVENT is
 *       accepted from any of them. From a nested state this leaves and re-enters ORDER_RECEIVED, which is why
 *       the history records an ORDER_RECEIVED row (ORDER_INITIALIZED and ORDER_RECEIVED itself do not).</li>
 *   <li>Shipping outcomes (CANCELLED, RETURNED, DELIVERED, IN_TRANSIT) are nested under SHIPPED, so entering them
 *       from outside SHIPPED records a SHIPPED row first.</li>
 *   <li>DELIVERED, RETURNED and CANCELLED immediately move on to ORDER_COMPLETED (AUTO_TRANSITION_EVENT).</li>
 *   <li>PACKAGE_FORK_EVENT starts two parallel tasks (packaging, billing). They only exist in memory, inside one
 *       {@link Session}; when both are done the order joins and moves to SHIPPED.</li>
 *   <li>A declined credit check fails the transition: the order ends in ERROR with the failure in the history notes.</li>
 * </ul>
 */
public final class OrderFlow {

    /** Order value above which a credit check is required. */
    public static final long CREDIT_CHECK_THRESHOLD = 100000L;

    /**
     * One entered state. {@code source} is null when the history row should start from the order's
     * currently persisted state (the usual case).
     */
    public record Step(OrderState source, OrderState target, OrderEvent label, OrderNotes notes) {
        static Step to(OrderState target, OrderEvent label) { return new Step(null, target, label, null); }
    }

    private static final Set<OrderState> NESTED_IN_RECEIVED = EnumSet.of(ORDER_INITIALIZED, CREDIT_CHOICE, CREDIT_CHECKING,
            CREDIT_DENIED, CREDIT_APPROVED, PAYMENT_PROCESSING, PAYMENT_CONFIRMED, PAYMENT_DECLINED, PACKING_FORK,
            ORDER_PACKAGING_START, ORDER_PACKAGING_DONE, SEND_BILL_START, SEND_BILL_DONE, READY_TO_SHIP_JOIN,
            SHIPPED, IN_TRANSIT, REACHED_DESTINATION, CANCELLED, RETURNED, DELIVERED);
    private static final Set<OrderState> FINISHED = EnumSet.of(IN_PROGRESS, ERROR, ORDER_COMPLETED);
    private static final Set<OrderState> AFTER_SHIPPED = EnumSet.of(IN_TRANSIT, REACHED_DESTINATION, CANCELLED, RETURNED, DELIVERED);

    private OrderFlow() { }

    /** Start a session at the persisted state. States the life cycle does not know start at ORDER_RECEIVED. */
    public static Session restore(OrderState persisted, boolean creditCheckRequired) {
        return new Session(persisted, creditCheckRequired);
    }

    public static boolean creditCheckRequired(java.math.BigDecimal totalOrderValue) {
        return totalOrderValue != null && totalOrderValue.compareTo(java.math.BigDecimal.valueOf(CREDIT_CHECK_THRESHOLD)) > 0;
    }

    /** The in-memory state of one run of events. Events sent to the same session see each other's effects. */
    public static final class Session {
        private final boolean creditCheckRequired;
        private OrderState current;
        // parallel tasks after PACKAGE_FORK_EVENT; null when no fork is active
        private OrderState packaging;
        private OrderState billing;

        private Session(OrderState persisted, boolean creditCheckRequired) {
            this.creditCheckRequired = creditCheckRequired;
            this.current = (persisted == null || FINISHED.contains(persisted) || NESTED_IN_RECEIVED.contains(persisted))
                    ? persisted : ORDER_RECEIVED;
        }

        public List<Step> send(OrderEvent event) {
            List<Step> out = new ArrayList<>();
            if (current == null || FINISHED.contains(current) || event == null) {
                return out;
            }
            switch (event) {
                case CREDIT_CHECKING_EVENT -> creditCheck(out);
                case CREDIT_APPROVED_EVENT -> when(current == CREDIT_CHECKING, out, CREDIT_APPROVED, event);
                case CREDIT_DECLINED_EVENT -> {
                    if (current == CREDIT_CHECKING) {
                        // the credit-denied action throws, so the transition fails and the order goes to ERROR
                        OrderNotes notes = new OrderNotes(CREDIT_CHECKING.name(), CREDIT_DENIED.name(), event.name(), "",
                                "Service Unavailable to check Credit: Target State = " + CREDIT_DENIED.name());
                        out.add(new Step(null, ERROR, FAILURE_EVENT, notes));
                        current = ERROR;
                    }
                }
                case PAYMENT_INIT_EVENT -> when(current == CREDIT_APPROVED, out, PAYMENT_PROCESSING, event);
                case PAYMENT_APPROVED_EVENT -> when(current == PAYMENT_PROCESSING, out, PAYMENT_CONFIRMED, event);
                case PAYMENT_DECLINED_EVENT -> when(current == PAYMENT_PROCESSING, out, PAYMENT_DECLINED, event);
                case PACKAGE_FORK_EVENT -> {
                    if (current == PAYMENT_CONFIRMED) {
                        out.add(Step.to(PACKING_FORK, event));
                        out.add(Step.to(ORDER_PACKAGING_START, event));
                        out.add(Step.to(SEND_BILL_START, event));
                        packaging = ORDER_PACKAGING_START;
                        billing = SEND_BILL_START;
                        current = PACKING_FORK;
                    }
                }
                case PACKAGE_EVENT -> {
                    if (packaging == ORDER_PACKAGING_START) {
                        packaging = ORDER_PACKAGING_DONE;
                        out.add(Step.to(ORDER_PACKAGING_DONE, event));
                        join(out, event);
                    } else if (packaging == null && current == ORDER_PACKAGING_START) {
                        current = ORDER_PACKAGING_DONE;
                        out.add(Step.to(ORDER_PACKAGING_DONE, event));
                    }
                }
                case ORDER_SEND_BILL_EVENT -> {
                    if (billing == SEND_BILL_START) {
                        billing = SEND_BILL_DONE;
                        out.add(Step.to(SEND_BILL_DONE, event));
                        join(out, event);
                    } else if (billing == null && current == SEND_BILL_START) {
                        current = SEND_BILL_DONE;
                        out.add(Step.to(SEND_BILL_DONE, event));
                    }
                }
                case ORDER_SHIPPED_EVENT -> when(current == READY_TO_SHIP_JOIN, out, SHIPPED, event);
                case ORDER_IN_TRANSIT_EVENT -> {
                    if (current == SHIPPED) {
                        enter(out, IN_TRANSIT, event);
                    } else if (AFTER_SHIPPED.contains(current) && current != IN_TRANSIT) {
                        out.add(Step.to(SHIPPED, event));
                        enter(out, IN_TRANSIT, event);
                    }
                }
                case SEND_FOR_DELIVERY_EVENT -> when(current == IN_TRANSIT, out, REACHED_DESTINATION, event);
                case ORDER_DELIVERED_EVENT -> when(current == REACHED_DESTINATION, out, DELIVERED, event);
                case ORDER_RETURNED_EVENT -> when(current == REACHED_DESTINATION, out, RETURNED, event);
                case ORDER_CANCELLED_EVENT -> {
                    if (current == REACHED_DESTINATION) {
                        enter(out, CANCELLED, event);
                    } else if (current == CREDIT_DENIED || current == PAYMENT_DECLINED) {
                        out.add(Step.to(SHIPPED, event));      // CANCELLED lives inside SHIPPED
                        enter(out, CANCELLED, event);
                    }
                }
                default -> { /* every other event is ignored in every state */ }
            }
            return out;
        }

        private void creditCheck(List<Step> out) {
            OrderState target = creditCheckRequired ? CREDIT_CHECKING : PAYMENT_PROCESSING;
            if (current == ORDER_RECEIVED || current == ORDER_INITIALIZED) {
                out.add(Step.to(target, CREDIT_CHECKING_EVENT));
            } else {
                out.add(Step.to(ORDER_RECEIVED, CREDIT_CHECKING_EVENT));     // leave and re-enter the parent
                out.add(Step.to(target, CREDIT_CHECKING_EVENT));
            }
            current = target;
            packaging = null;
            billing = null;
        }

        private void when(boolean applicable, List<Step> out, OrderState target, OrderEvent event) {
            if (applicable) {
                enter(out, target, event);
            }
        }

        private void enter(List<Step> out, OrderState target, OrderEvent event) {
            out.add(Step.to(target, event));
            current = target;
            if (target == DELIVERED || target == RETURNED || target == CANCELLED) {
                out.add(Step.to(ORDER_COMPLETED, AUTO_TRANSITION_EVENT));
                current = ORDER_COMPLETED;
            }
        }

        /** When both parallel tasks are done the order joins and moves on to SHIPPED. */
        private void join(List<Step> out, OrderEvent event) {
            if (packaging == ORDER_PACKAGING_DONE && billing == SEND_BILL_DONE) {
                out.add(new Step(PACKING_FORK, SHIPPED, event, null));
                current = SHIPPED;
                packaging = null;
                billing = null;
            }
        }
    }
}
