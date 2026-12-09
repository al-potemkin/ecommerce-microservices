# API Gateway

Single entry point of the system, built on Spring Cloud Gateway (WebFlux).

## Responsibilities

- Routes requests to the services.
- Validates Keycloak JWTs, checks roles and forwards the token.
- Limits request rate per IP and per user (counters in Redis).
- Protects calls with a circuit breaker and timeouts.
- Handles CORS for the frontend.
- Hosts one Swagger UI for all services (`dev` profile).

## Routes

| Path                | Service           |
|---------------------|-------------------|
| `/api/products/**`  | product-service   |
| `/api/inventory/**` | inventory-service |
| `/api/order/**`     | order-service     |
| `/api/users/**`     | user-service      |

`/internal/**` is not routed.

## Access

| Request                                                  | Who                    |
|----------------------------------------------------------|------------------------|
| `GET /api/products/**`, `/actuator/health/**`, preflight | public                 |
| Other `/api/products/**`                                 | `PRODUCT_MANAGER`      |
| `/api/inventory/**`                                      | `INVENTORY_MANAGER`    |
| Everything else                                          | any authenticated user |

Roles are read from `realm_access.roles`. Finer rules (for example `ORDER_MANAGER`) are checked by the services.

## Resilience

| Setting             | Value                                                               |
|---------------------|---------------------------------------------------------------------|
| Rate limit per IP   | 2000 requests per 10 s                                              |
| Rate limit per user | 10 requests/s, burst 200                                            |
| Circuit breaker     | opens at 50% failures (window 10, minimum 5 calls), stays open 10 s |
| Timeouts            | connect 2 s, response 5 s                                           |

If Redis is down, the IP limiter lets requests through. An open circuit returns `503` with `Retry-After: 10`.

## Errors

Gateway errors are `application/problem+json` with `title`, `status`, `detail`, `instance`, `code`, `timestamp`,
`traceId`, `source` and `errors[]`.

## Configuration

| Variable                                                                                | Description                                        |
|-----------------------------------------------------------------------------------------|----------------------------------------------------|
| `PRODUCT_SERVICE_URL`, `INVENTORY_SERVICE_URL`, `ORDER_SERVICE_URL`, `USER_SERVICE_URL` | Upstream services                                  |
| `KEYCLOAK_ISSUER_URI`                                                                   | Expected token issuer                              |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`                                            | Rate limiter storage                               |
| `CORS_ALLOWED_ORIGINS`                                                                  | Allowed origins (`http://localhost:5173` in `dev`) |