# Product Service

Perfume catalog: products, volume variants, filters. Spring Boot, MongoDB, Redis, Kafka.

## Model

One document per perfume with its variants inside. A variant has a unique `sku`, `volumeMl`, `price`, `active` and
`inStock`.

- New products are inactive. Activation requires at least one active variant.
- Deactivating the last active variant deactivates the product.
- `inStock` is informational and is maintained from inventory events.

## API

| Method and path                           | Access             | Description                               |
|-------------------------------------------|--------------------|-------------------------------------------|
| `GET /api/products`                       | public             | Catalog with filters, sorting and paging  |
| `GET /api/products/filters`               | public             | Filter values with counts and price range |
| `GET /api/products/{id}`                  | public             | Product card                              |
| `POST /api/products`                      | `PRODUCT_MANAGER`  | Create                                    |
| `PUT /api/products/{id}`                  | `PRODUCT_MANAGER`  | Update general fields                     |
| `POST /api/products/{id}/activate`        | `PRODUCT_MANAGER`  | Activate                                  |
| `DELETE /api/products/{id}`               | `PRODUCT_MANAGER`  | Deactivate                                |
| `POST /api/products/{id}/variants`        | `PRODUCT_MANAGER`  | Add a variant                             |
| `PATCH /api/products/{id}/variants/{sku}` | `PRODUCT_MANAGER`  | Change price or activity                  |
| `GET /internal/variants?skus=`            | `INTERNAL_SERVICE` | Variant data for other services           |
| `PUT /internal/variants/{sku}/stock`      | `INTERNAL_SERVICE` | Set the `inStock` flag                    |

Catalog parameters: `brand`, `gender`, `scent`, `volume`, `priceMin`, `priceMax`, `inStock`, `sort`, `page`, `size` (
default 20, max 100). Customers see only active products; `PRODUCT_MANAGER` also sees inactive ones in the list and
card.

Error codes: `EMPTY_UPDATE`, `PRODUCT_NOT_FOUND`, `VARIANT_NOT_FOUND`, `SKU_ALREADY_EXISTS`, `NO_ACTIVE_VARIANTS`,
`VARIANT_CONFLICT`.

## Events

| Direction | Topic                              | Types                                                                                                                      |
|-----------|------------------------------------|----------------------------------------------------------------------------------------------------------------------------|
| Produces  | `product-events` (key: product id) | `PRODUCT_CREATED`, `PRODUCT_ACTIVATED`, `PRODUCT_DEACTIVATED`, `VARIANT_ADDED`, `VARIANT_ACTIVATED`, `VARIANT_DEACTIVATED` |
| Consumes  | `inventory-events`                 | `SKU_IN_STOCK`, `SKU_OUT_OF_STOCK`                                                                                         |

Events are Avro. They are published through a transactional outbox in MongoDB (requires a replica set). A failed
consumed message is retried 3 times and then sent to `inventory-events.DLT`; unknown SKUs go there without retries.

## Cache

Redis keeps public product cards and the list of available filter values for 30 minutes. Changes evict the affected
entries. If Redis is unavailable, requests are served from MongoDB.

## Configuration

| Variable                                                                                    | Description      |
|---------------------------------------------------------------------------------------------|------------------|
| `MONGODB_HOST`, `MONGODB_PORT`, `PRODUCT_DB_NAME`, `PRODUCT_DB_USER`, `PRODUCT_DB_PASSWORD` | MongoDB          |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`                                                | Cache            |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL`                                            | Kafka            |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI`                                                         | Token validation |