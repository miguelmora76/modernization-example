package io.fusion.air.microservice.adapters.statemachine.reservation.core;

import io.fusion.air.microservice.domain.statemachine.reservation.ReservationEvent;
import io.fusion.air.microservice.domain.statemachine.reservation.ReservationNotes;
import io.fusion.air.microservice.domain.statemachine.reservation.ReservationState;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static io.fusion.air.microservice.domain.statemachine.reservation.ReservationEvent.*;
import static io.fusion.air.microservice.domain.statemachine.reservation.ReservationState.*;

/**
 * The reservation life cycle as plain code (it replaces spring-statemachine).
 *
 * A pure function of (persisted state, event, facts about the reservation). It returns the states entered, in order,
 * each with the state the history row starts from and the event it records. The rules reproduce what the library did
 * (pinned by the golden files under src/test/resources/golden):
 * <ul>
 *   <li>IN_PROGRESS holds four independent tracks: hotel, rental, flight and payment. A persisted state belongs to
 *       one track; the other tracks are taken to be at their start.</li>
 *   <li>The booking requests and PAYMENT_REQUEST_EVENT are accepted anywhere inside IN_PROGRESS.</li>
 *   <li>Entering TRIP_CONFIRMED completes the reservation; entering TRIP_CANCELLED starts the rollback, which asks
 *       for the first booking that exists (flight, then rental, then hotel) to be rolled back.</li>
 *   <li>A declined hotel booking fails the transition and the reservation ends in ERROR with the failure in the notes.</li>
 *   <li>FAILURE_EVENT sent from outside the machine has no failure to record and is an error.</li>
 * </ul>
 */
public final class ReservationFlow {

    /** What the rules need to know about the reservation. */
    public record Facts(boolean valid, boolean hotel, boolean rental, boolean flight, boolean allAcksReceived) { }

    /** One entered state, with the state its history row starts from. */
    public record Step(ReservationState source, ReservationState target, ReservationEvent label, ReservationNotes notes) {
        static Step of(ReservationState source, ReservationState target, ReservationEvent label) {
            return new Step(source, target, label, null);
        }
    }

    private static final Set<ReservationState> HOTEL = EnumSet.of(HOTEL_BOOKING_INIT, HOTEL_CHOICE, HOTEL_BOOKING_REQUEST,
            HOTEL_BOOKING_CONFIRMED, HOTEL_BOOKING_DECLINED, HOTEL_BOOKING_ROLLBACK, HOTEL_BOOKING_CANCELLED);
    private static final Set<ReservationState> RENTAL = EnumSet.of(RENTAL_BOOKING_INIT, RENTAL_CHOICE, RENTAL_BOOKING_REQUEST,
            RENTAL_BOOKING_CONFIRMED, RENTAL_BOOKING_DECLINED, RENTAL_BOOKING_ROLLBACK, RENTAL_BOOKING_CANCELLED);
    private static final Set<ReservationState> FLIGHT = EnumSet.of(FLIGHT_BOOKING_INIT, FLIGHT_CHOICE, FLIGHT_BOOKING_REQUEST,
            FLIGHT_BOOKING_CONFIRMED, FLIGHT_BOOKING_DECLINED, FLIGHT_BOOKING_ROLLBACK, FLIGHT_BOOKING_CANCELLED);
    private static final Set<ReservationState> PAYMENT = EnumSet.of(PAYMENT_REQUEST_INIT, PAYMENT_APPROVED, PAYMENT_DECLINED,
            SEND_INVOICE, SEND_TRAVEL_DETAILS, TRIP_CONFIRMED, TRIP_CANCELLED, ROLLBACK_IN_PROGRESS);
    private static final Set<ReservationState> TOP_LEVEL = EnumSet.of(RESERVATION_REQUEST_RECEIVED, RESERVATION_REQUIRED,
            RESERVATION_INITIALIZED, RESERVATION_INVALID, ERROR, ROLLBACK, ROLLBACK_ACK_IN_PROGRESS, ROLLBACK_COMPLETED,
            RESERVATION_TERMINATED, RESERVATION_COMPLETED);

    private ReservationFlow() { }

    private static boolean insideInProgress(ReservationState s) {
        return s == IN_PROGRESS || HOTEL.contains(s) || RENTAL.contains(s) || FLIGHT.contains(s) || PAYMENT.contains(s);
    }

    /**
     * The states entered when {@code event} arrives for a reservation persisted at {@code persisted}.
     * @throws IllegalStateException for FAILURE_EVENT sent from inside IN_PROGRESS (nothing describes the failure)
     */
    public static List<Step> fire(ReservationState persisted, ReservationEvent event, Facts f) {
        List<Step> out = new ArrayList<>();
        if (persisted == null || event == null) {
            return out;
        }
        if (insideInProgress(persisted)) {
            insideInProgress(persisted, event, f, out);
        } else {
            ReservationState top = TOP_LEVEL.contains(persisted) ? persisted : RESERVATION_REQUEST_RECEIVED;
            topLevel(top, event, f, out);
        }
        return out;
    }

    private static void topLevel(ReservationState top, ReservationEvent event, Facts f, List<Step> out) {
        switch (event) {
            case RESERVATION_VALIDATION_EVENT -> {
                if (top == RESERVATION_REQUEST_RECEIVED) {
                    out.add(Step.of(RESERVATION_REQUEST_RECEIVED, f.valid() ? RESERVATION_INITIALIZED : RESERVATION_INVALID, event));
                }
            }
            case RESERVATION_INIT_EVENT -> {
                if (top == RESERVATION_INITIALIZED) {
                    out.add(Step.of(RESERVATION_INITIALIZED, IN_PROGRESS, event));
                }
            }
            case ROLLBACK_COMPLETE_EVENT -> {
                if (top == ROLLBACK && f.allAcksReceived()) {
                    out.add(Step.of(ROLLBACK, RESERVATION_TERMINATED, event));
                }
            }
            default -> { /* ignored (the rollback acknowledgements re-enter the same state, which records nothing) */ }
        }
    }

    private static void insideInProgress(ReservationState s, ReservationEvent event, Facts f, List<Step> out) {
        ReservationState hotel = HOTEL.contains(s) ? s : HOTEL_BOOKING_INIT;
        ReservationState rental = RENTAL.contains(s) ? s : RENTAL_BOOKING_INIT;
        ReservationState flight = FLIGHT.contains(s) ? s : FLIGHT_BOOKING_INIT;
        ReservationState payment = PAYMENT.contains(s) ? s : PAYMENT_REQUEST_INIT;
        switch (event) {
            case HOTEL_BOOKING_REQUEST_EVENT -> { if (f.hotel()) out.add(Step.of(IN_PROGRESS, HOTEL_BOOKING_REQUEST, event)); }
            case RENTAL_BOOKING_REQUEST_EVENT -> { if (f.rental()) out.add(Step.of(IN_PROGRESS, RENTAL_BOOKING_REQUEST, event)); }
            case FLIGHT_BOOKING_REQUEST_EVENT -> { if (f.flight()) out.add(Step.of(IN_PROGRESS, FLIGHT_BOOKING_REQUEST, event)); }
            case PAYMENT_REQUEST_EVENT -> out.add(Step.of(IN_PROGRESS, PAYMENT_REQUEST_INIT, event));

            case HOTEL_BOOKING_CONFIRMED_EVENT -> next(hotel == HOTEL_BOOKING_REQUEST, out, HOTEL_BOOKING_REQUEST, HOTEL_BOOKING_CONFIRMED, event);
            case HOTEL_BOOKING_COMPLETED_EVENT -> next(hotel == HOTEL_BOOKING_CONFIRMED, out, HOTEL_BOOKING_CONFIRMED, IN_PROGRESS, event);
            case HOTEL_BOOKING_DECLINED_EVENT -> {
                if (hotel == HOTEL_BOOKING_REQUEST) {
                    // the hotel-declined action throws, so the transition fails and the reservation goes to ERROR
                    ReservationNotes notes = new ReservationNotes(HOTEL_BOOKING_REQUEST.name(), HOTEL_BOOKING_DECLINED.name(),
                            event.name(), "", "Service Unavailable: HOTEL BOOKING: Target State = " + HOTEL_BOOKING_DECLINED.name());
                    out.add(new Step(IN_PROGRESS, ERROR, FAILURE_EVENT, notes));
                }
            }
            case RENTAL_BOOKING_CONFIRMED_EVENT -> next(rental == RENTAL_BOOKING_REQUEST, out, RENTAL_BOOKING_REQUEST, RENTAL_BOOKING_CONFIRMED, event);
            case RENTAL_BOOKING_COMPLETED_EVENT -> next(rental == RENTAL_BOOKING_CONFIRMED, out, RENTAL_BOOKING_CONFIRMED, IN_PROGRESS, event);
            case RENTAL_BOOKING_DECLINED_EVENT -> next(rental == RENTAL_BOOKING_REQUEST, out, RENTAL_BOOKING_REQUEST, RENTAL_BOOKING_DECLINED, event);
            case FLIGHT_BOOKING_CONFIRMED_EVENT -> next(flight == FLIGHT_BOOKING_REQUEST, out, FLIGHT_BOOKING_REQUEST, FLIGHT_BOOKING_CONFIRMED, event);
            case FLIGHT_BOOKING_COMPLETED_EVENT -> next(flight == FLIGHT_BOOKING_CONFIRMED, out, FLIGHT_BOOKING_CONFIRMED, IN_PROGRESS, event);
            case FLIGHT_BOOKING_DECLINED_EVENT -> next(flight == FLIGHT_BOOKING_REQUEST, out, FLIGHT_BOOKING_REQUEST, FLIGHT_BOOKING_DECLINED, event);

            case PAYMENT_CONFIRMED_EVENT -> next(payment == PAYMENT_REQUEST_INIT, out, PAYMENT_REQUEST_INIT, PAYMENT_APPROVED, event);
            case PAYMENT_DECLINED_EVENT -> next(payment == PAYMENT_REQUEST_INIT, out, PAYMENT_REQUEST_INIT, PAYMENT_DECLINED, event);
            case SEND_INVOICE_EVENT -> next(payment == PAYMENT_APPROVED, out, PAYMENT_APPROVED, SEND_INVOICE, event);
            case SEND_TRAVEL_DETAILS_EVENT -> next(payment == SEND_INVOICE, out, SEND_INVOICE, SEND_TRAVEL_DETAILS, event);
            case TRIP_CONFIRMED_EVENT -> {
                if (payment == SEND_TRAVEL_DETAILS) {
                    out.add(Step.of(SEND_TRAVEL_DETAILS, TRIP_CONFIRMED, event));
                    out.add(Step.of(TRIP_CONFIRMED, RESERVATION_COMPLETED, AUTO_TRANSITION_EVENT));   // entry action
                }
            }
            case AUTO_TRANSITION_EVENT -> next(payment == TRIP_CONFIRMED, out, TRIP_CONFIRMED, RESERVATION_COMPLETED, event);
            case TRIP_CANCELLED_EVENT -> {
                if (payment == PAYMENT_DECLINED) {
                    out.add(Step.of(PAYMENT_DECLINED, TRIP_CANCELLED, event));
                    startRollback(out, f);                                                              // entry action
                }
            }
            case START_ROLLBACK_EVENT -> { if (payment == TRIP_CANCELLED) startRollback(out, f); }
            case FLIGHT_ROLLBACK_EVENT, RENTAL_ROLLBACK_EVENT, HOTEL_ROLLBACK_EVENT ->
                    next(payment == ROLLBACK_IN_PROGRESS, out, ROLLBACK_IN_PROGRESS, ROLLBACK_ACK_IN_PROGRESS, event);

            case ROLLBACK_EVENT -> {
                if (hotel == HOTEL_BOOKING_CANCELLED || rental == RENTAL_BOOKING_CANCELLED || flight == FLIGHT_BOOKING_CANCELLED) {
                    ReservationState from = hotel == HOTEL_BOOKING_CANCELLED ? hotel
                            : rental == RENTAL_BOOKING_CANCELLED ? rental : flight;
                    out.add(Step.of(from, ROLLBACK, event));
                }
            }
            case FAILURE_EVENT -> throw new IllegalStateException(
                    "FAILURE_EVENT received without a failure to record (state " + s + ")");
            default -> { /* ignored */ }
        }
    }

    /** Entering ROLLBACK_IN_PROGRESS: the first existing booking (flight, rental, hotel) is asked to roll back. */
    private static void startRollback(List<Step> out, Facts f) {
        out.add(Step.of(TRIP_CANCELLED, ROLLBACK_IN_PROGRESS, START_ROLLBACK_EVENT));
        ReservationEvent first = f.flight() ? FLIGHT_ROLLBACK_EVENT : f.rental() ? RENTAL_ROLLBACK_EVENT
                : f.hotel() ? HOTEL_ROLLBACK_EVENT : null;
        if (first != null) {
            out.add(Step.of(ROLLBACK_IN_PROGRESS, ROLLBACK_ACK_IN_PROGRESS, first));
        }
    }

    private static void next(boolean applicable, List<Step> out, ReservationState from, ReservationState to, ReservationEvent event) {
        if (applicable) {
            out.add(Step.of(from, to, event));
        }
    }
}
