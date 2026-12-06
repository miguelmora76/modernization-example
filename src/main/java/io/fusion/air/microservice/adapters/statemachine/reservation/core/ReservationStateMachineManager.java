/**
 * (C) Copyright 2023 Araf Karsh Hamid
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.fusion.air.microservice.adapters.statemachine.reservation.core;
// Custom
import io.fusion.air.microservice.adapters.statemachine.reservation.config.ReservationHistoryService;
import io.fusion.air.microservice.adapters.statemachine.reservation.config.ReservationStateDetails;
import io.fusion.air.microservice.domain.entities.reservation.ReservationEntity;
import io.fusion.air.microservice.domain.exceptions.InputDataException;
import io.fusion.air.microservice.domain.ports.services.ReservationStateMachineService;
import io.fusion.air.microservice.domain.statemachine.reservation.ReservationEvent;
import io.fusion.air.microservice.domain.statemachine.reservation.ReservationState;
// Spring
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.context.annotation.RequestScope;
// Spring State Machine
// Java
import java.util.List;
import org.slf4j.Logger;
import static java.lang.invoke.MethodHandles.lookup;
import static org.slf4j.LoggerFactory.getLogger;

/**
 * Reservation Service
 * Reservation Processing is implemented with Spring State Machine
 *
 * 1. Request for Hotel Booking
 * 2. Request for Rental Booking
 * 3. Request for Flight Booking
 * 4. Request for Payment
 * 5. Request to Send Invoices and Travel Plans
 *
 * @author: Araf Karsh Hamid
 * @version:
 * @date:
 */
@Service
@RequestScope
public class ReservationStateMachineManager implements ReservationStateMachineService {

    // Set Logger -> Lookup will automatically determine the class name.
    private static final Logger log = getLogger(lookup().lookupClass());

    @Autowired
    private ReservationHistoryService reservationHistoryService;


    /**
     * Check for Valid Reservation
     *
     * @param reservation
     * @return
     */
    @Override
    public void reservationValidation(ReservationEntity reservation) {
        sendEvent(ReservationEvent.RESERVATION_VALIDATION_EVENT, reservation);
    }

    /**
     * Initialize Reservation
     *
     * @param reservation
     */
    @Override
    public void reservationInit(ReservationEntity reservation) {
        sendEvent(ReservationEvent.RESERVATION_INIT_EVENT, reservation);
    }

    /**
     * Hotel booking request
     *
     * @param reservation
     */
    @Override
    public void hotelBookingRequest(ReservationEntity reservation) {
        sendEvent(ReservationEvent.HOTEL_BOOKING_REQUEST_EVENT, reservation);
    }

    /**
     * Hotel Booking Confirmed
     *
     * @param reservation
     */
    @Override
    public void hotelBookingConfirmed(ReservationEntity reservation) {
        sendEvent(ReservationEvent.HOTEL_BOOKING_CONFIRMED_EVENT, reservation);
    }

    /**
     * Hotel Booking declined
     *
     * @param reservation
     */
    @Override
    public void hotelBookingDeclined(ReservationEntity reservation) {
        sendEvent(ReservationEvent.HOTEL_BOOKING_DECLINED_EVENT, reservation);
    }

    /**
     * Hotel Booking Rollback
     *
     * @param reservation
     */
    @Override
    public void hotelBookingRollback(ReservationEntity reservation) {
        sendEvent(ReservationEvent.HOTEL_ROLLBACK_EVENT, reservation);
    }

    /**
     * Rental booking request
     *
     * @param reservation
     */
    @Override
    public void rentalBookingRequest(ReservationEntity reservation) {
        sendEvent(ReservationEvent.RENTAL_BOOKING_REQUEST_EVENT, reservation);
    }

    /**
     * Rental Booking Confirmed
     *
     * @param reservation
     */
    @Override
    public void rentalBookingConfirmed(ReservationEntity reservation) {
        sendEvent(ReservationEvent.RENTAL_BOOKING_CONFIRMED_EVENT, reservation);
    }

    /**
     * Rental Booking declined
     *
     * @param reservation
     */
    @Override
    public void rentalBookingDeclined(ReservationEntity reservation) {
        sendEvent(ReservationEvent.RENTAL_BOOKING_DECLINED_EVENT, reservation);
    }

    /**
     * Rental Booking Rollback
     *
     * @param reservation
     */
    @Override
    public void rentalBookingRollback(ReservationEntity reservation) {
        sendEvent(ReservationEvent.RENTAL_ROLLBACK_EVENT, reservation);
    }

    /**
     * Flight booking request
     *
     * @param reservation
     */
    @Override
    public void flightBookingRequest(ReservationEntity reservation) {
        sendEvent(ReservationEvent.FLIGHT_BOOKING_REQUEST_EVENT, reservation);
    }

    /**
     * Flight Booking Confirmed
     *
     * @param reservation
     */
    @Override
    public void flightBookingConfirmed(ReservationEntity reservation) {
        sendEvent(ReservationEvent.FLIGHT_BOOKING_CONFIRMED_EVENT, reservation);
    }

    /**
     * Flight Booking declined
     *
     * @param reservation
     */
    @Override
    public void flightBookingDeclined(ReservationEntity reservation) {
        sendEvent(ReservationEvent.FLIGHT_BOOKING_DECLINED_EVENT, reservation);
    }

    /**
     * Flight Booking Rollback
     *
     * @param reservation
     */
    @Override
    public void flightBookingRollback(ReservationEntity reservation) {
        sendEvent(ReservationEvent.FLIGHT_ROLLBACK_EVENT, reservation);
    }

    /**
     * Payment request
     *
     * @param reservation
     */
    @Override
    public void paymentRequest(ReservationEntity reservation) {
        sendEvent(ReservationEvent.PAYMENT_REQUEST_EVENT, reservation);
    }

    /**
     * Payment Confirmed
     *
     * @param reservation
     */
    @Override
    public void paymentConfirmed(ReservationEntity reservation) {
        sendEvent(ReservationEvent.PAYMENT_CONFIRMED_EVENT, reservation);
    }

    /**
     * Payment declined
     *
     * @param reservation
     */
    @Override
    public void paymentDeclined(ReservationEntity reservation) {
        sendEvent(ReservationEvent.PAYMENT_DECLINED_EVENT, reservation);
    }

    /**
     * Invoice
     *
     * @param reservation
     */
    @Override
    public void sendInvoice(ReservationEntity reservation) {
        sendEvent(ReservationEvent.SEND_INVOICE_EVENT, reservation);
    }

    /**
     * Send Travel Plans
     *
     * @param reservation
     */
    @Override
    public void sendTravelPlans(ReservationEntity reservation) {
        sendEvent(ReservationEvent.SEND_TRAVEL_DETAILS_EVENT, reservation);
    }

    /**
     * Trip Confirmed
     *
     * @param reservation
     */
    @Override
    public void tripConfirmed(ReservationEntity reservation) {
        sendEvent(ReservationEvent.TRIP_CONFIRMED_EVENT, reservation);
    }

    /**
     * Trip Cancelled
     *
     * @param reservation
     */
    @Override
    public void tripCancelled(ReservationEntity reservation) {
        sendEvent(ReservationEvent.TRIP_CANCELLED_EVENT, reservation);
    }

    /**
     * Sends Multiple Events to the State Machine
     * @param reservation
     * @param events
     */
    public void multipleEvents(ReservationEntity reservation, List<ReservationEvent> events) {
        sendEvent(reservation, events);
    }

    // =======================================================================================================
    // Restore State Machine and Send Message / Event to State Machine
    // =======================================================================================================

    /**
     * Send an event to the reservation: apply the life cycle rules to the persisted state and
     * record each entered state in the reservation history.
     * @param event
     * @param reservation
     */
    public void sendEvent(ReservationEvent event, ReservationEntity reservation) {
        validateInputs(event, reservation);
        sendEvent(reservation, List.of(event));
    }

    private void sendEvent(ReservationEntity reservation, List<ReservationEvent> events) {
        validateInputs(events, reservation);
        log.info("Restore Reservation Flow For Reservation Id = "+reservation.getReservationId()
                +" ReservationState = "+reservation.getReservationState());
        ReservationFlow.Facts facts = new ReservationFlow.Facts(
                reservation.isValidReservations(),
                reservation.isHotelReservationRequired(),
                reservation.isRentalReservationRequired(),
                reservation.isFlightReservationRequired(),
                reservation.isAllAcksReceived());
        for(ReservationEvent event : events) {
            log.info("SENDING MESSAGE >> "+event.name());
            for(ReservationFlow.Step step : ReservationFlow.fire(reservation.getReservationState(), event, facts)) {
                saveStep(reservation, step);
            }
        }
    }

    /** Record one entered state in the reservation history (a failure to save is logged, as before). */
    private void saveStep(ReservationEntity reservation, ReservationFlow.Step step) {
        try {
            reservationHistoryService.saveReservationHistory(step.source(), step.target(), step.label(), reservation, step.notes());
        } catch (Exception e) {
            log.error("ERROR saving the reservation history! "+e.getMessage(), e);
        } finally {
            log.info("CHANGE RESERVATION STATE FROM >> [{}] TO ({})  Based on Event <{}>", step.source(), step.target(), step.label());
        }
    }

    private boolean validateInputs(ReservationEvent event, ReservationEntity reservation) {
        if(event == null) {
            throw new InputDataException("Invalid ReservationEvent! to Send Event");
        }
        if(reservation == null) {
            throw new InputDataException("Invalid Reservation! to Send Event");
        }
        return true;
    }

    private boolean validateInputs(List<ReservationEvent> events, ReservationEntity reservation) {
        if(events == null) {
            throw new InputDataException("Invalid ReservationEvent! to Send Event");
        }
        if(reservation == null) {
            throw new InputDataException("Invalid Reservation! to Send Event");
        }
        return true;
    }
}
