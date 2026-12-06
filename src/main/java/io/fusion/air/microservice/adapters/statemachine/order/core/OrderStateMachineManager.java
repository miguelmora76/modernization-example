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
package io.fusion.air.microservice.adapters.statemachine.order.core;
// Custom
import io.fusion.air.microservice.adapters.statemachine.order.config.OrderHistoryService;
import io.fusion.air.microservice.adapters.statemachine.order.config.OrderStateDetails;
import io.fusion.air.microservice.domain.entities.order.OrderEntity;
import io.fusion.air.microservice.domain.exceptions.InputDataException;
import io.fusion.air.microservice.domain.ports.services.OrderStateMachineService;
import io.fusion.air.microservice.domain.statemachine.order.OrderConstants;
import io.fusion.air.microservice.domain.statemachine.order.OrderEvent;
import io.fusion.air.microservice.domain.statemachine.order.OrderState;
// Spring
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
// Spring State Machine
// Java
import org.slf4j.Logger;
import org.springframework.web.context.annotation.RequestScope;

import java.util.List;

import static java.lang.invoke.MethodHandles.lookup;
import static org.slf4j.LoggerFactory.getLogger;

/**
 * Order Service
 * Order Processing is implemented with Spring State Machine
 * 1. Request for Credit
 * 2. Payment Processing
 * 3. Shipping the Product
 *
 * @author: Araf Karsh Hamid
 * @version:
 * @date:
 */
@Service
@RequestScope
public class OrderStateMachineManager implements OrderStateMachineService {

    // Set Logger -> Lookup will automatically determine the class name.
    private static final Logger log = getLogger(lookup().lookupClass());



    @Autowired
    private OrderStateDetails orderStateDetails;

    @Autowired
    private OrderHistoryService orderHistoryService;

    /**
     * STEP 1:
     * Credit Check Event
     * @param order
     * @return
     */
    @Override
    public void creditCheckRequest(OrderEntity order) {
        sendEvent(OrderEvent.CREDIT_CHECKING_EVENT, order);
    }

    /**
     * Credit Approved Event
     * @param order
     */
    @Override
    public void creditApproved(OrderEntity order) {
        sendEvent(OrderEvent.CREDIT_APPROVED_EVENT, order);
    }

    /**
     * Credit Declined Event
     * @param order
     */
    @Override
    public void creditDeclined(OrderEntity order) {
        sendEvent(OrderEvent.CREDIT_DECLINED_EVENT, order);
    }

    /**
     * STEP 2:
     * Payment Init Event
     * @param order
     * @return
     */
    @Override
    public void paymentInit(OrderEntity order) {
        sendEvent(OrderEvent.PAYMENT_INIT_EVENT, order);
    }

    /**
     * Payment Approved
     * @param order
     * @return
     */
    @Override
    public void paymentApproved(OrderEntity order) {
        sendEvent(OrderEvent.PAYMENT_APPROVED_EVENT, order);
    }

    /**
     * Payment Declined Event
     * @param order
     * @return
     */
    @Override
    public void paymentDeclined(OrderEntity order) {
        sendEvent(OrderEvent.PAYMENT_DECLINED_EVENT, order);
    }

    /**
     * Package Fork - Parallel Processing: Order Packaging
     *
     * @param order
     * @return
     */
    @Override
    public void packageFork(OrderEntity order) {
        sendEvent(OrderEvent.PACKAGE_FORK_EVENT, order);
    }

    /**
     * Package the Order
     * @param order
     * @return
     */
    @Override
    public void orderPackage(OrderEntity order) {
        sendEvent(OrderEvent.PACKAGE_EVENT, order);
    }

    /**
     * Package Fork - Parallel Processing: Send Bill Notification
     *
     * @param order
     * @return
     */
    @Override
    public void sendBill(OrderEntity order) {
        sendEvent(OrderEvent.ORDER_SEND_BILL_EVENT, order);
    }

    /**
     * Ready to Ship once the Order is Packaged
     *
     * @param order
     * @return
     */
    @Override
    public void readyToShip(OrderEntity order) {
        sendEvent(OrderEvent.ORDER_READY_TO_SHIP_EVENT, order);
    }

    /**
     * Ship the Product Event
     *
     * @param order
     * @return
     */
    @Override
    public void shipTheProduct(OrderEntity order) {
        sendEvent(OrderEvent.ORDER_SHIPPED_EVENT, order);
    }

    /**
     * Order In Transit
     *
     * @param order
     * @return
     */
    @Override
    public void orderInTransit(OrderEntity order) {
        sendEvent(OrderEvent.ORDER_IN_TRANSIT_EVENT, order);
    }

    /**
     * Send For Delivery Event
     *
     * @param order
     * @return
     */
    @Override
    public void sendForDelivery(OrderEntity order) {
        sendEvent(OrderEvent.SEND_FOR_DELIVERY_EVENT, order);
    }

    /**
     * Order Delivered Event
     *
     * @param order
     */
    @Override
    public void orderDelivered(OrderEntity order) {
        sendEvent(OrderEvent.ORDER_DELIVERED_EVENT, order);
    }

    /**
     * Order Returned Event
     *
     * @param order
     */
    @Override
    public void orderReturned(OrderEntity order) {
        sendEvent(OrderEvent.ORDER_RETURNED_EVENT, order);
    }

    /**
     * Order Cancelled Event
     * @param order
     */
    public void orderCancelled(OrderEntity order) {
        sendEvent(OrderEvent.ORDER_CANCELLED_EVENT, order);
    }

    /**
     * Sends Multiple Events to the State Machine
     * @param order
     * @param events
     */
    public void multipleEvents(OrderEntity order, List<OrderEvent> events) {
        sendEvent(order, events);
    }

    // =======================================================================================================
    // Restore State Machine and Send Message / Event to State Machine
    // =======================================================================================================

    /**
     * Send Message/Event to State Machine
     * @param event
     * @param order
     */
    private void sendEvent(OrderEvent event, OrderEntity order) {
        validateInputs(event, order);
        sendEvent(order, List.of(event));
    }

    /**
     * Send one or more events to the order. Events in the same call share one in-memory run of the
     * life cycle (needed for the parallel packaging / billing tasks), starting from the persisted state.
     */
    private void sendEvent(OrderEntity order, List<OrderEvent> events) {
        validateInputs(events, order);
        log.info("Restore Order Flow For Order Id = "+order.getOrderId()+" OrderState = "+order.getOrderState());
        orderStateDetails.addOrder(order);
        OrderFlow.Session session = OrderFlow.restore(order.getOrderState(),
                OrderFlow.creditCheckRequired(order.getTotalOrderValue()));
        for(OrderEvent event : events) {
            orderStateDetails.setEvent(event);
            for(OrderFlow.Step step : session.send(event)) {
                saveStep(order, step);
            }
        }
    }

    /** Record one entered state in the order history (a failure to save is logged, as before, and does not stop the flow). */
    private void saveStep(OrderEntity order, OrderFlow.Step step) {
        OrderState source = (step.source() != null) ? step.source() : order.getOrderState();
        try {
            orderHistoryService.saveOrderHistory(source, step.target(), step.label(), order, step.notes());
        } catch (Exception e) {
            log.error("ERROR saving the order history! "+e.getMessage(), e);
        } finally {
            log.info("CHANGE ORDER STATE FROM >> [{}] TO ({})  Based on Event <{}>", source, step.target(), step.label());
        }
    }

    private boolean validateInputs(OrderEvent event, OrderEntity order) {
        if(event == null) {
            throw new InputDataException("Invalid OrderEvent! to Send Event");
        }
        if(order == null) {
            throw new InputDataException("Invalid Order! to Send Event");
        }
        return true;
    }

    private boolean validateInputs(List<OrderEvent> events, OrderEntity order) {
        if(events == null) {
            throw new InputDataException("Invalid OrderEvent! to Send Event");
        }
        if(order == null) {
            throw new InputDataException("Invalid Order! to Send Event");
        }
        return true;
    }
}
