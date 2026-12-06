# Stage 7: spring-statemachine replaced by plain code

spring-statemachine 4.0.2 was the newest release and has no Spring 7 build, so it was removed.

## Method (characterize, then replace)
1. Before touching any code, the real library's behaviour was recorded through the REST API:
   - `OrderStateMachineGoldenTest` / `ReservationStateMachineGoldenTest`: realistic event sequences (happy paths, declines, rollback, invalid and unknown events).
   - `StateMachineProbeGoldenTest`: for **every** persisted state and **every** event (and the variants that change the rules: order value above/below the credit threshold; reservations with all, flight-only, no bookings, all rollbacks acknowledged), force the entity into that state, send the event and record HTTP status, final state, result and the new history rows. About 7,000 combinations, deterministic across runs.
2. `OrderFlow` and `ReservationFlow` (pure functions, no Spring or database) were written from those recordings.
3. The managers now call the flows and save each entered state through the unchanged `OrderHistoryService` / `ReservationHistoryService`.
4. All three golden suites pass unchanged on the new code, and the recorded files were not re-recorded.

Removed: 13 classes (configs, actions, guards, error handlers, listeners, interceptors) and the dependency. Kept: enums, entities, history services, service interfaces and controllers.

## Behaviour deliberately preserved (these are quirks of the library, now written down as rules)
- A cancelled order from `PAYMENT_DECLINED` records `PAYMENT_DECLINED -> SHIPPED -> CANCELLED -> ORDER_COMPLETED`.
- Sending `CREDIT_CHECKING_EVENT` again from a later state records a hop through `ORDER_RECEIVED`.
- The reservation rollback stops at `ROLLBACK_ACK_IN_PROGRESS` (acknowledgement events re-enter the same state and record nothing), so `ROLLBACK_COMPLETE_EVENT` only fires if all acknowledgements were already counted.
- `FAILURE_EVENT` sent directly: ignored for orders, HTTP 500 for reservations inside `IN_PROGRESS` (there is no failure to record).
- Unknown persisted states (`SUSPENDED`, `JOIN_SHIPMENT`, ...) behave like the initial state.

## Cost / risk
- The probe adds about 30 s to the build.
- The goldens prove equivalence only for the recorded combinations: single events from every state, plus the multi-event fork run the order service issues. Other multi-event sequences inside one call are not covered.
- The rules are now ordinary code: each quirk above can be fixed on purpose, with the goldens showing exactly what changes.
