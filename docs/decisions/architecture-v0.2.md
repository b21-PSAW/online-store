# Architecture Decisions

Status: **agreed baseline (v0.3)** — change via PR.
Scope: component boundaries, integration style, order state model, reliability mechanisms.
Related: [data model](../architecture/data-model.md) · [integration contracts](../architecture/integration-contracts.md)

## 1. Components

| Component | Type | Owns data | Notes |
|---|---|---|---|
| Store | in-house service | `store_db` | Users, products, orders, **warehouses & stock**, saga orchestration |
| Bank | external (simulated) | `bank_db` | Accounts, transfers, refunds |
| DeliveryCo | external (simulated) | `deliveryco_db` | Deliveries; configurable loss probability per stage |
| EmailService | external (simulated) | none | Logs/"sends" notifications |

**Warehouse is inside the Store** (separate stock records per warehouse, not a separate service).
The spec lists Bank, DeliveryCo and EmailService as external; warehouses are in-house. Keeping
them in the Store lets order creation and stock reservation happen in **one local DB transaction**,
avoiding an extra distributed failure point.

Store authenticates users by username and password and stores password hashes in `store_db`.
Store administrator operations need only backend/API access, not an admin frontend.
Adjustable simulation settings live in the owning service's `application.yml`: DeliveryCo's per-stage delay
(about 5 seconds) and loss probability (about 5%), Store's cancellation-window delay, and Bank's simulated delay.

## 2. Integration

| Interaction | Style | Rationale |
|---|---|---|
| Frontend → Store | REST | User actions need an immediate response |
| Store → Warehouse | In-process, same local transaction as the order | Atomic reserve; no network failure mode |
| Store → Bank | Synchronous REST, `Idempotency-Key: PAYMENT-{orderId}` / `REFUND-{orderId}` | Payment result is needed before continuing; the key makes retry after a timeout safe |
| Store → DeliveryCo | RabbitMQ, direct publish | Long-running, asynchronous by nature |
| DeliveryCo → Store | RabbitMQ, deduplicated by `eventId` | Status updates are events; must survive restarts |
| Store → EmailService | RabbitMQ, direct publish | Email must not block or fail the main flow |

All consumers: **durable queues + manual ack**. In Spring this is the default listener ack mode (`AUTO`):
RabbitMQ's auto-ack is off, and the container ACKs only after the listener method returns normally;
if it throws, the message is requeued. (Not the same as RabbitMQ "auto-ack", which ACKs on delivery.)
Queue names and message formats: see [integration contracts](../architecture/integration-contracts.md).

## 3. Order state model

Three fields instead of one overloaded status:

```text
order.status         CREATED → STOCK_RESERVED → PAID → DELIVERY_REQUESTED
                     → REQUEST_RECEIVED → PICKED_UP → IN_TRANSIT → DELIVERED
                     terminal alternatives: CANCELLED, LOST
order.paymentStatus  NONE / PAID / REFUND_PENDING / REFUNDED
order.failureReason  PAYMENT_DECLINED / PAYMENT_TIMEOUT / CUSTOMER_CANCELLED / PACKAGE_LOST
```

Example: Bank is down during a refund → `status=CANCELLED, paymentStatus=REFUND_PENDING`, retried until `REFUNDED`.

Stock: each warehouse row keeps `available` and `reserved`. Reserve at order time; **finalise**
(reserved → arranged) only after payment succeeds and DeliveryCo confirms pickup is arranged with
`REQUEST_RECEIVED`; **release** on cancel/failure.

## 4. Order processing (happy path)

Each order contains one product type in any quantity; no shopping cart is required.

1. `POST /orders` → Store checks combined stock across all warehouses. **If insufficient, the request is
   rejected with `409 Conflict` and no order is created** (no email, nothing to refund). Otherwise Store
   creates the order + reserves stock (one or more warehouses) in one transaction → `STOCK_RESERVED`.
2. Store calls Bank `POST /payments` with `PAYMENT-{orderId}` → `PAID` (timeout handling: §5).
3. **Cancellation window**: configurable delay before the delivery request is sent. Store records `paid_at`; a
   scheduled job picks up `PAID` orders whose `paid_at` is older than the window, so the window survives a
   Store restart (no in-memory timers).
4. Store sends the delivery request:
   1. conditional update `PAID → DELIVERY_REQUESTED` (only succeeds if the customer hasn't cancelled);
   2. if that succeeded, publish `DELIVERY_REQUESTED` to RabbitMQ;
   3. if publishing fails, revert `DELIVERY_REQUESTED → PAID` and retry later.

   Cancel and send are mutually exclusive: both are conditional updates from `PAID`, so exactly one wins.
   The cancellation cut-off is the moment Store sends the request (spec: "before the Store sends the
   delivery request"). Stock remains reserved.
5. DeliveryCo arranges pickup, **then** publishes `REQUEST_RECEIVED`; Store records the status and finalises
   the reserved stock. No email for this stage.
6. DeliveryCo publishes `PICKED_UP`, `IN_TRANSIT`, `DELIVERED` (or `LOST`); Store updates the order and
   publishes an email event to RabbitMQ for each of these statuses.

### Cancellation and refund

- While the order is still `PAID` or earlier (i.e. before Store sends the delivery request), the customer may
  cancel; Store marks it `CANCELLED` (`failureReason=CUSTOMER_CANCELLED`) and releases the reserved stock.
- If payment has not succeeded, there is no payment to refund.
- If payment has succeeded, Store requests a refund from Bank using `REFUND-{orderId}` and notifies the customer
  of the refund status via EmailService (through RabbitMQ). If the refund cannot be completed immediately, Store
  keeps `REFUND_PENDING`, notifies the customer of that status, and retries as described in F6; when the refund
  succeeds, Store sets `REFUNDED` and notifies the customer of the updated status.

### Lost package

`LOST` is a separate terminal status (not `CANCELLED`), `failureReason=PACKAGE_LOST`. Stock was already
finalised at `REQUEST_RECEIVED` and is **not** restored — the goods have left the warehouse. Store emails the
customer that the package was lost. Automatic refund is second priority (would reuse the `REFUND-{orderId}` flow).

## 5. Reliability mechanisms

- **Bank idempotency + retry on timeout**: Bank stores the idempotency key + result; a repeated key returns the
  original result and never moves money twice. A timeout only means Store didn't get an answer in time — Bank may
  still complete the transfer. So on a payment timeout Store **retries with the same `PAYMENT-{orderId}` key**
  (up to 2 times) to obtain the real outcome. Only if Bank still doesn't answer does Store treat it as F2:
  release the reservation, cancel with `PAYMENT_TIMEOUT`, notify the customer.
- **Idempotent consumer**: every message carries `eventId, eventType, orderId, occurredAt`; Store records handled
  ids in `processed_events` (same transaction as the order update) and ACKs duplicates without reprocessing.
- **Status only moves forward**: a late or replayed older delivery status is logged and ignored.
- **Consumer errors (no DLQ)**: transient failures (DB/Bank unavailable) → throw, so the message is requeued and
  processed after recovery. Messages that can never succeed (unknown order, invalid state, malformed) → log WARN
  and return normally (ACK), so they cannot loop forever. We deliberately do **not** set
  `default-requeue-rejected: false`, which would also drop messages on transient failures.
- **Cancel vs. ship race**: conditional state update (`OrderRepository.transitionStatus`) — see §4 step 4.
- **Producer side**: Store publishes directly (no outbox). A crash between a DB update and publishing can leave a
  message unsent; we accept this risk and discuss it in the report as a limitation.
- **Logging**: timestamped, `orderId` in MDC on every line, for live diagnosis.

### Failure points (report needs ≥4, implement ≥2)

| # | Failure | Handling | Implement? |
|---|---|---|---|
| F1 | EmailService / DeliveryCo down, then recovers | Messages queue up (durable), processed on recovery | ✅ demo |
| F2 | Bank declines, or times out | Timeout → retry with same key; still failing / declined → release reservation, `CANCELLED` + `failureReason`, notify customer | ✅ demo |
| F3 | Package lost (loss prob. = 100% for demo) | `LOST`, stock stays deducted, notify customer; auto-refund later | MVP; refund later |
| F4 | Duplicate / out-of-order delivery status message | `processed_events` dedup; status only moves forward | report |
| F6 | Bank down during refund | `REFUND_PENDING`, retried | report |

## 6. Decisions

| Question | Decision |
|---|---|
| Warehouse in Store vs. separate service | In Store |
| Frontend | React + Vite + JavaScript |
| Failure scenarios to demo | F1 + F2 |
| Insufficient stock | `409 Conflict`, no order created |
| Lost package | Terminal `LOST`, no stock restore, email; auto-refund low priority |
| Bank timeout | Retry with same idempotency key (≤2), then F2 |
| Outbox / DLQ / retry-backoff | Not implemented (see §5) |
| Message contracts | [integration-contracts.md](../architecture/integration-contracts.md) |
