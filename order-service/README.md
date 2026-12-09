# Order Service

Orders, their statuses and returns. Spring Boot, PostgreSQL, Flyway, Kafka.

## Order creation

1. Variant names and prices are requested from product-service.
2. Stock is reserved in inventory-service.
3. The order is saved as `AWAITING_PAYMENT` together with an outbox event.

The `Idempotency-Key` header makes retries safe: the same user and key give the same order. Items and delivery data are
stored as a snapshot.

Calls to other services use a client credentials token (connect timeout 2 s, read timeout 5 s).

## Statuses

| From               | To                             |
|--------------------|--------------------------------|
| `AWAITING_PAYMENT` | `PAID`, `CANCELLED`, `EXPIRED` |
| `PAID`             | `SHIPPED`, `RETURN_REQUESTED`  |
| `SHIPPED`          | `RETURN_REQUESTED`             |
| `RETURN_REQUESTED` | `RETURNED`, `RETURN_REJECTED`  |

A shipped order can be returned within 14 days.

## API

| Method and path                                  | Access          | Description                   |
|--------------------------------------------------|-----------------|-------------------------------|
| `POST /api/order`                                | user            | Create                        |
| `GET /api/order`                                 | user            | Own orders                    |
| `GET /api/order/{id}`                            | user            | Own order                     |
| `POST /api/order/{id}/cancel`                    | user            | Cancel before payment         |
| `POST /api/order/{id}/return`                    | user            | Request a return              |
| `GET /api/order/manage`                          | `ORDER_MANAGER` | All orders, optional `status` |
| `GET /api/order/manage/{id}`                     | `ORDER_MANAGER` | Any order                     |
| `POST /api/order/manage/{id}/ship`               | `ORDER_MANAGER` | Mark as shipped               |
| `POST /api/order/manage/{id}/return/confirm`     | `ORDER_MANAGER` | Confirm a return              |
| `POST /api/order/manage/{id}/return/reject`      | `ORDER_MANAGER` | Reject a return               |
| `POST /api/order/dev/{orderId}/payment?success=` | `dev` profile   | Payment stub                  |

Error codes: `ORDER_NOT_FOUND`, `INVALID_ORDER_TRANSITION`, `INSUFFICIENT_STOCK`, `ITEMS_UNAVAILABLE`,
`RESERVATION_RELEASED`, `RESERVATION_ALREADY_COMMITTED`, `RETURN_WINDOW_EXPIRED`, `UPSTREAM_ERROR`.

## Events

| Direction | Topic                | Purpose                                                            |
|-----------|----------------------|--------------------------------------------------------------------|
| Produces  | `order-events`       | every status change                                                |
| Consumes  | `payment-events`     | success: commit stock, `PAID`; failure: release stock, `CANCELLED` |
| Consumes  | `reservation-events` | `RESERVATION_EXPIRED`: `EXPIRED`                                   |

Events are published through a transactional outbox. Failed consumed messages go to `<topic>.DLT`.

## Configuration

| Variable                                                                                | Description      |
|-----------------------------------------------------------------------------------------|------------------|
| `ORDER_DB_HOST`, `ORDER_DB_PORT`, `ORDER_DB_NAME`, `ORDER_DB_USER`, `ORDER_DB_PASSWORD` | PostgreSQL       |
| `PRODUCT_SERVICE_URL`, `INVENTORY_SERVICE_URL`                                          | Dependencies     |
| `KEYCLOAK_TOKEN_URI`, `ORDER_SERVICE_SECRET`                                            | Service token    |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL`                                        | Kafka            |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI`                                                     | Token validation |