# Integration Contracts

How the services talk to each other. Agree on this before writing producers/consumers; change it only via PR.

## 0. Ownership and Java interfaces inside the Store

"One interface, both ends owned by one person": whoever owns an external service also owns the Store-side code
that talks to it. Inside the Store, owners meet only at these Java interfaces (package `comp5348.store`):

| Interface | Implemented by | Called by |
|---|---|---|
| `integration.payment.PaymentGateway` (+ `PaymentRequest`, `PaymentResult`) | **B** | A |
| `integration.delivery.DeliveryRequestPublisher` (+ `DeliveryRequest`) | **C** | A |
| `integration.notification.NotificationPublisher` (+ `EmailNotification`) | **C** | A |
| `integration.delivery.DeliveryStatusHandler` | **A** | C (`delivery.status` listener) |
| `service.OrderService` (+ `OrderView`) | **A** | D (REST controllers) |

| Owner | Scope |
|---|---|
| **A** | Store business core: order placement + multi-warehouse reservation, payment orchestration (decline/timeout → cancel + release), cancellation-window job, cancel/refund, `applyDeliveryStatus` (dedup, forward-only, finalise stock, LOST) |
| **B** | Bank service + Store's `PaymentGateway` implementation (HTTP client, timeout, retry with same key) |
| **C** | DeliveryCo + all Store-side RabbitMQ code (publish delivery requests, consume `delivery.status`, publish emails) |
| **D** | Frontend + Store REST API for the frontend (login, products, orders via `OrderService`) + EmailService |

Each interface ships with a temporary stub (`Stub*`, `Logging*`, `Pending*`) so the Store starts before the real
code exists. **When you add the real implementation, delete the stub** — `InterfaceWiringTests` fails if both exist.
Call the interfaces, never another owner's internals, and change a signature only via PR.

## 1. RabbitMQ

### Queues

All queues are **durable**; all messages are **persistent** (Spring's default). Messages go through the
default exchange with routing key = queue name. **Every service declares the queues it uses** (producer and
consumer both — declaring is idempotent), so services can start in any order.

| Queue | Producer → Consumer | Message |
|---|---|---|
| `delivery.requests` | Store → DeliveryCo | `DELIVERY_REQUESTED` |
| `delivery.status` | DeliveryCo → Store | `DELIVERY_STATUS` |
| `email.notifications` | Store → EmailService | `EMAIL_NOTIFICATION` |

```java
// in each service that uses the queue
@Bean Queue deliveryRequests() { return new Queue("delivery.requests"); } // durable by default
```

### Common fields (every message)

| Field | Type | Notes |
|---|---|---|
| `eventId` | string (UUID) | One UUID per logical event; resending the same event keeps its id. Used for deduplication. |
| `eventType` | string | See below |
| `orderId` | number | Store order id |
| `occurredAt` | string | ISO-8601 UTC, e.g. `2026-10-13T05:30:00Z` |

### `DELIVERY_REQUESTED` — Store → DeliveryCo (`delivery.requests`)

Sent after the cancellation window, once Store has won `PAID → DELIVERY_REQUESTED`.

```json
{
  "eventId": "0b6f2c3e-8f1a-4c55-9a51-2f1f8c7d1a10",
  "eventType": "DELIVERY_REQUESTED",
  "orderId": 42,
  "occurredAt": "2026-10-13T05:30:00Z",
  "recipientName": "customer",
  "recipientEmail": "customer@example.com",
  "productName": "Mechanical Keyboard",
  "pickups": [
    { "warehouseId": 1, "warehouseAddress": "1 George St, Sydney NSW", "quantity": 5 },
    { "warehouseId": 2, "warehouseAddress": "10 Church St, Parramatta NSW", "quantity": 3 }
  ]
}
```

DeliveryCo dedup: `deliveries.order_id` is unique — if a delivery for this `orderId` already exists, log and ACK.

### `DELIVERY_STATUS` — DeliveryCo → Store (`delivery.status`)

One message per stage: `REQUEST_RECEIVED`, `PICKED_UP`, `IN_TRANSIT`, `DELIVERED`, or `LOST`.
DeliveryCo sends `REQUEST_RECEIVED` only **after** it has stored the delivery and arranged pickup.

```json
{
  "eventId": "7c1d9e44-2b6a-4a8e-9f3c-6d2e1b0a5f77",
  "eventType": "DELIVERY_STATUS",
  "orderId": 42,
  "occurredAt": "2026-10-13T05:30:05Z",
  "deliveryId": 7,
  "status": "PICKED_UP"
}
```

Store rules:
- **Dedup**: if `eventId` is in `processed_events`, log "duplicate event ignored" and ACK.
- **Only move forward**: apply the status only if it is later than the order's current status
  (`REQUEST_RECEIVED < PICKED_UP < IN_TRANSIT < DELIVERED`; `LOST` from any of these). A late or replayed
  older status is logged and ACKed without changing the order.
- `REQUEST_RECEIVED` → finalise reserved stock (per `order_allocations`). No email.
- `PICKED_UP`, `IN_TRANSIT`, `DELIVERED` → update order + send email.
- `LOST` → `status=LOST, failureReason=PACKAGE_LOST`, stock stays deducted, send email. (Auto-refund: later.)
- Order update + `processed_events` insert happen in **one transaction**.

DeliveryCo simulation settings (`deliveryco/src/main/resources/application.yml`):

```yaml
deliveryco:
  stage-delay-ms: 5000      # ~5 s between stages
  loss-probability: 0.05    # per stage; set 1.0 to demo F3
```

### `EMAIL_NOTIFICATION` — Store → EmailService (`email.notifications`)

Store composes the text; EmailService only "sends" (logs) it.

```json
{
  "eventId": "c3a8e1f2-5d4b-4e6a-8b7c-1f2e3d4c5b6a",
  "eventType": "EMAIL_NOTIFICATION",
  "orderId": 42,
  "occurredAt": "2026-10-13T05:30:06Z",
  "recipientEmail": "customer@example.com",
  "template": "ORDER_PICKED_UP",
  "subject": "Your order #42 has been picked up",
  "body": "Your Mechanical Keyboard x8 has been picked up and is on its way."
}
```

`template` is one of:

| Template | When |
|---|---|
| `ORDER_PICKED_UP` / `ORDER_IN_TRANSIT` / `ORDER_DELIVERED` | delivery stages (required by spec) |
| `ORDER_CANCELLED` | customer cancel or payment failure (body says why) |
| `ORDER_LOST` | package lost |
| `REFUND_PENDING` / `REFUNDED` | refund status after a paid order is cancelled |

EmailService logs one line per email, e.g.
`2026-10-13 16:30:06.123 INFO [42] EmailSender - EMAIL to=customer@example.com template=ORDER_PICKED_UP subject="..."`.
Duplicates are harmless here (worst case: same email logged twice), so no dedup table.

### Consumer error handling (no DLQ)

Listeners use Spring's default ack mode (`AUTO`), which is **manual ack at the RabbitMQ level**: the container
ACKs only after the listener method returns normally; if it throws, the message is requeued.
So the rule is:
- **Transient problem** (DB down, Bank unreachable) → **throw**, the message is retried later.
- **Message can never succeed** (unknown order, invalid state, malformed JSON) → **log a WARN and return**
  (ACK). Never throw for these, or the message loops forever.

Do **not** set `default-requeue-rejected: false`: it would also drop messages on transient failures and break
"process after recovery" (F1).

### JSON conversion

Producer and consumer use different Java classes for the same message, so ignore the sender's type header:

```java
@Bean
public MessageConverter jsonMessageConverter() {
    Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
    converter.setTypePrecedence(Jackson2JavaTypeMapper.TypePrecedence.INFERRED); // use the listener's parameter type
    return converter;
}
```

Message classes are plain Java `record`s defined in each service (no shared module).

## 2. Bank REST API (Store → Bank)

Base URL `http://localhost:8081`. Store sends the `Idempotency-Key` header; Bank stores it in
`bank_transactions.idempotency_key`.

### `POST /api/payments`

```http
POST /api/payments
Idempotency-Key: PAYMENT-42
Content-Type: application/json

{ "orderId": 42, "fromAccount": "CUST-001", "toAccount": "STORE-001", "amount": 1032.00 }
```

### `POST /api/refunds`

```http
POST /api/refunds
Idempotency-Key: REFUND-42
Content-Type: application/json

{ "orderId": 42, "fromAccount": "STORE-001", "toAccount": "CUST-001", "amount": 1032.00 }
```

### Response (both)

`200 OK` whenever the request was processed — check `status`:

```json
{ "transactionId": 15, "idempotencyKey": "PAYMENT-42", "status": "COMPLETED", "failureReason": null }
```

```json
{ "transactionId": 16, "idempotencyKey": "PAYMENT-43", "status": "FAILED", "failureReason": "INSUFFICIENT_FUNDS" }
```

- Same `Idempotency-Key` again → **same response**, no money moved (that's what makes retry safe).
- `failureReason`: `INSUFFICIENT_FUNDS`, `ACCOUNT_NOT_FOUND`.
- `400` only for malformed requests (missing header, negative amount).

### Timeout & retry (Store side)

- Store's HTTP client timeout: **3 s** (configurable).
- On timeout: retry with the **same** `Idempotency-Key`, up to 2 times. If still no answer → F2:
  cancel with `failureReason=PAYMENT_TIMEOUT`, release stock, email the customer. (Agreed — see architecture §5.)

Bank demo setting (`bank/src/main/resources/application.yml`):

```yaml
bank:
  simulated-delay-ms: 0   # set e.g. 5000 to force a Store timeout for the F2 demo
```

## 3. Store REST API (Frontend → Store)

Member D owns the customer-facing Store REST controllers. The detailed endpoint, session, error, order-status and
frontend-integration contract is defined in [Store REST API Contract](store-rest-api-contract.md).
