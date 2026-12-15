# Store Customer REST API Contract

## 1. API Overview

| Endpoint | Auth | Success | Implementation |
|---|---|---|---|
| `POST /api/auth/login` | Public | 200 | D — Auth |
| `GET /api/auth/me` | Required | 200 | D — Auth |
| `POST /api/auth/logout` | Required | 204 | D — Auth |
| `GET /api/products` | Public | 200 | D — Product |
| `POST /api/orders` | Required | 201 | D Controller → A `placeOrder` |
| `GET /api/orders` | Required | 200 | D Controller → A `listOrders` |
| `GET /api/orders/{id}` | Required | 200 | D Controller → A `getOrder` |
| `POST /api/orders/{id}/cancel` | Required | 200 | D Controller → A `cancelOrder` |

All APIs use JSON, except responses with no body. Collection responses are JSON arrays.

## 2. Authentication & Common Rules

- Store uses server-side `HttpSession` with an `HttpOnly`, `SameSite=Lax` cookie.
- Login validates username/password against the existing BCrypt hash. Only server-verified identity is stored in the session.
- Protected APIs derive `userId` from the authenticated session, never from client-supplied input.
- `/api/auth/me` returns the current user; `/api/auth/logout` invalidates the session.
- Missing or expired sessions return `401 UNAUTHENTICATED`.
- State-changing requests require `X-Requested-With: XMLHttpRequest`, with trusted-origin checks and restricted CORS. Invalid requests are rejected with `403 FORBIDDEN`.
- Session expiration, cookie settings and trusted origins are configurable. 
- During development, React uses relative `/api` URLs through the Vite proxy to Store.

## 3. Endpoints & Data Contracts

### Authentication

#### `POST /api/auth/login`

Request:

```json
{
  "username": "customer",
  "password": "COMP5348"
}
```

Success: `200 OK`, establishes session.

```json
{
  "user": {
    "id": 1,
    "username": "customer",
    "email": "customer@example.com"
  }
}
```

Invalid credentials: `401 INVALID_CREDENTIALS`.

`GET /api/auth/me` returns the same safe user object for the authenticated session.

`POST /api/auth/logout` invalidates the session and returns `204 No Content`.

Never expose `passwordHash` or `bankAccountNumber`.

### Products

#### `GET /api/products`

Returns `200 OK` with an array of products:

```json
[
  {
    "id": 1,
    "name": "Mechanical Keyboard",
    "description": "Hot-swappable 75% keyboard",
    "price": 129.00
  }
]
```

`description` may be null. Aggregated warehouse availability is not included in this version.

### Orders

#### `POST /api/orders`

Request:

```json
{
  "productId": 1,
  "quantity": 2
}
```

Calls `OrderService.placeOrder(authenticatedUserId, productId, quantity)`.

Success: `201 Created`, `Location: /api/orders/{id}`, with the complete `OrderView`.

Payment processing is asynchronous, so the initial status is normally `STOCK_RESERVED`, not `PAID`.

Specific errors: `400 BAD_REQUEST`, `409 INSUFFICIENT_STOCK`, `409 ORDER_CONFLICT`.

#### `GET /api/orders`

Returns `200 OK` with the authenticated user's orders as an array of `OrderView`, newest first. Returns `[]` if empty.

#### `GET /api/orders/{id}`

Returns `200 OK` with the matching `OrderView`.

Missing orders and orders belonging to another user both return `404 ORDER_NOT_FOUND`.

#### `POST /api/orders/{id}/cancel`

Calls `OrderService.cancelOrder(authenticatedUserId, id)`.

Success: `200 OK` with the updated `OrderView`. Repeated cancellation of an already-cancelled order also returns `200`.

If cancellation is no longer allowed, return `409 CANCELLATION_NOT_ALLOWED`.

### `OrderView`

REST responses preserve the existing Java `OrderView` fields:

```json
{
  "id": 42,
  "productId": 1,
  "productName": "Mechanical Keyboard",
  "quantity": 2,
  "unitPrice": 129.00,
  "totalAmount": 258.00,
  "status": "STOCK_RESERVED",
  "paymentStatus": "NONE",
  "failureReason": null,
  "cancellable": true,
  "createdAt": "2026-10-19T05:20:00Z",
  "updatedAt": "2026-10-19T05:20:00Z"
}
```

`Instant` values use ISO-8601 strings; `BigDecimal` values use JSON numbers; enums use their Java names.

### Common Error Format

```json
{
  "status": 409,
  "code": "INSUFFICIENT_STOCK",
  "message": "Not enough stock to fulfil this order."
}
```

| HTTP | Error Code | Meaning |
|---|---|---|
| 400 | `BAD_REQUEST` | Invalid request or product |
| 401 | `INVALID_CREDENTIALS` | Login failed |
| 401 | `UNAUTHENTICATED` | No valid session |
| 403 | `FORBIDDEN` | Request security checks failed |
| 404 | `ORDER_NOT_FOUND` | Order missing or not owned by user |
| 409 | `INSUFFICIENT_STOCK` | Insufficient combined warehouse stock |
| 409 | `ORDER_CONFLICT` | Order could not be placed due to concurrent stock updates. |
| 409 | `CANCELLATION_NOT_ALLOWED` | Order is no longer cancellable |
| 500 | `INTERNAL_ERROR` | Unexpected server error |

Unexpected errors must not reveal internal exceptions, stack traces or database information. General authentication and security errors apply to relevant endpoints without being repeated in each endpoint description.

## 4. Order and Payment Semantics

The frontend must interpret `status`, `paymentStatus` and `failureReason` together.

| Stage | `status` | Meaning |
|---|---|---|
| Processing | `CREATED`, `STOCK_RESERVED` | Order creation and stock reservation occur first; payment is processed asynchronously after reservation. `POST /api/orders` normally returns `STOCK_RESERVED`, not `PAID`. |
| Paid / Pre-dispatch | `PAID` | Payment confirmed; the order remains cancellable until dispatch. |
| Shipping | `DELIVERY_REQUESTED` → `REQUEST_RECEIVED` → `PICKED_UP` → `IN_TRANSIT` | Delivery request initiated (cancellation no longer allowed), followed by DeliveryCo progress. |
| Done | `DELIVERED`, `LOST` | Terminal delivery states. |
| Cancelled | `CANCELLED` | Check `failureReason` and `paymentStatus` for cancellation and refund details. |

`paymentStatus`: `NONE`, `PAID`, `REFUND_PENDING`, `REFUNDED`.

`failureReason`: `PAYMENT_DECLINED`, `PAYMENT_TIMEOUT`, `CUSTOMER_CANCELLED`, `PACKAGE_LOST`. `STOCK_UNAVAILABLE` also exists in the enum, but insufficient stock normally returns `409` before an order is created.

Frontend rules:

- Use `OrderView.cancellable` to determine whether to display Cancel. The backend remains authoritative. On `409 CANCELLATION_NOT_ALLOWED`, refresh the order.
- Poll active orders for status updates. A `CANCELLED` order with `REFUND_PENDING` requires continued polling until `REFUNDED`.
- `PAYMENT_TIMEOUT` means the Store could not confirm the Bank outcome. Do not claim that no money was taken.
