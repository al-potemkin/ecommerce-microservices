# Inventory Service

Stock levels and reservations per SKU. Spring Boot, PostgreSQL, Flyway, Kafka.

## Concepts

- `available = onHand - reserved`.
- A stock record with zero quantity is created for every SKU announced by product-service.
- Customers never see quantities, only the `inStock` flag in the catalog.

## Reservation lifecycle

| Status      | How it is reached                                     |
|-------------|-------------------------------------------------------|
| `RESERVED`  | order is created (all items or none)                  |
| `COMMITTED` | payment succeeded, stock is deducted                  |
| `RELEASED`  | payment failed, order cancelled, or 15 minutes passed |
| `RETURNED`  | return confirmed, stock is added back                 |

Reserve, commit and release are idempotent by `orderId`. Stock rows are locked in SKU order, so the last unit cannot be
sold twice.

## API

| Method and path                                 | Access              | Description                |
|-------------------------------------------------|---------------------|----------------------------|
| `GET /api/inventory/stock`                      | `INVENTORY_MANAGER` | List, optional `productId` |
| `GET /api/inventory/stock/{sku}`                | `INVENTORY_MANAGER` | One SKU                    |
| `POST /api/inventory/stock/{sku}/receipts`      | `INVENTORY_MANAGER` | Receive goods              |
| `PUT /api/inventory/stock/{sku}/on-hand`        | `INVENTORY_MANAGER` | Set the counted quantity   |
| `POST /internal/reservations`                   | `INTERNAL_SERVICE`  | Reserve                    |
| `POST /internal/reservations/{orderId}/commit`  | `INTERNAL_SERVICE`  | Commit                     |
| `POST /internal/reservations/{orderId}/release` | `INTERNAL_SERVICE`  | Release                    |
| `GET /internal/reservations/{orderId}`          | `INTERNAL_SERVICE`  | Current state              |

Error codes: `STOCK_ITEM_NOT_FOUND`, `RESERVATION_NOT_FOUND`, `INSUFFICIENT_STOCK`, `RESERVATION_RELEASED`,
`RESERVATION_ALREADY_COMMITTED`, `STOCK_BELOW_RESERVED`.

## Events

| Direction | Topic                | Purpose                                    |
|-----------|----------------------|--------------------------------------------|
| Consumes  | `product-events`     | create stock records                       |
| Consumes  | `order-events`       | on `ORDER_RETURNED`, return items to stock |
| Produces  | `inventory-events`   | `SKU_IN_STOCK`, `SKU_OUT_OF_STOCK`         |
| Produces  | `reservation-events` | `RESERVATION_EXPIRED`                      |

Events are published through a transactional outbox. Failed consumed messages go to `<topic>.DLT` after retries.

## Background jobs

| Job                                                                          | Schedule       |
|------------------------------------------------------------------------------|----------------|
| Outbox relay                                                                 | every second   |
| Reservation expiry                                                           | every minute   |
| Cleanup of sent outbox rows (older than 7 days)                              | hourly         |
| Cleanup of finished reservations (committed or released, older than 30 days) | daily at 03:30 |

## Configuration

| Variable or property                                                                                        | Description                      |
|-------------------------------------------------------------------------------------------------------------|----------------------------------|
| `INVENTORY_DB_HOST`, `INVENTORY_DB_PORT`, `INVENTORY_DB_NAME`, `INVENTORY_DB_USER`, `INVENTORY_DB_PASSWORD` | PostgreSQL                       |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL`                                                            | Kafka                            |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI`                                                                         | Token validation                 |
| `app.reservation.ttl-minutes`                                                                               | Reservation lifetime, default 15 |
