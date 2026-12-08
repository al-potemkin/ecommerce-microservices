# E-Commerce Microservices Architecture

Backend of an educational online perfume shop built with Spring Boot microservices. It works together with the **ZORIA** frontend: https://github.com/al-potemkin/zoria

## Architecture Overview

![Architecture Diagram](architecture.png)

Solid arrows are HTTP and SMTP calls, dashed arrows are Kafka events.

## Technologies

- Java 21, Spring Boot 4 (MVC and WebFlux), Spring Cloud Gateway
- Kafka and Schema Registry (Avro)
- Redis
- PostgreSQL and MongoDB
- Flyway (database migrations)
- Docker and Docker Compose
- Resilience4j
- Keycloak (OAuth2 / OpenID Connect)
- Spring Security
- Elasticsearch, Filebeat, Kibana

## Included Services

- **ZORIA** (https://github.com/al-potemkin/zoria): storefront and management panels (React, TypeScript)
- [**API Gateway**](api-gateway): routing, JWT validation, rate limiting, circuit breaker
- [**Product Service**](product-service): product catalog and filters
- [**Inventory Service**](inventory-service): stock levels and reservations
- [**Order Service**](order-service): orders, statuses and returns
- [**User Service**](user-service): customer profile and delivery address
- [**Notification Service**](notification-service): order status emails
- **Keycloak** (https://www.keycloak.org/): authentication and authorization
- **Kafka + Schema Registry** (https://kafka.apache.org/): asynchronous communication
- **Kafka UI** (https://github.com/provectus/kafka-ui): topics and consumers, http://localhost:8082
- **Redis** (https://redis.io/): catalog cache and gateway rate limiting
- **PostgreSQL / MongoDB** (https://www.postgresql.org/, https://www.mongodb.com/): persistent data
- **Mailpit** (https://mailpit.axllent.org/): local mail inbox, http://localhost:8025
- **Kibana** (https://www.elastic.co/kibana): logs and alerts, http://localhost:5601

## Service Communication

| From | To | Channel | Purpose |
|---|---|---|---|
| Order | Product | REST | variant prices |
| Order | Inventory | REST | reserve, commit, release stock |
| User | Keycloak | REST | change email |
| Product | Inventory | `product-events` | new products and variants |
| Inventory | Product | `inventory-events` | in stock / out of stock |
| Inventory | Order | `reservation-events` | reservation updates |
| Order | Inventory, Notification | `order-events` | order status changes |
| Payment stub | Order | `payment-events` | payment result |

## Environment Variables

The values below are the ones used inside Docker Compose. `<...>` marks a value you set in `.env`.

### Product Service

| Variable Name | Description | Example Value |
|---|---|---|
| `MONGODB_HOST` | Hostname of MongoDB | `product-mongo` |
| `MONGODB_PORT` | Port of MongoDB | `27017` |
| `PRODUCT_DB_NAME` | Database name | `<db-name>` |
| `PRODUCT_DB_USER` | Database user | `<db-user>` |
| `PRODUCT_DB_PASSWORD` | Database password | `<password>` |
| `REDIS_HOST` | Hostname of the Redis cache | `product-redis` |
| `REDIS_PORT` | Port of the Redis cache | `6379` |
| `REDIS_PASSWORD` | Redis password | `<password>` |
| `JWT_ISSUER_URI` | Token issuer | `http://localhost:8180/realms/ecommerce` |
| `JWT_JWK_SET_URI` | Keycloak keys endpoint | `http://keycloak:8080/realms/ecommerce/protocol/openid-connect/certs` |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka bootstrap servers | `kafka:9092` |
| `SCHEMA_REGISTRY_URL` | Schema Registry endpoint | `http://schema-registry:8081` |

### Order Service

| Variable Name | Description | Example Value |
|---|---|---|
| `PRODUCT_SERVICE_URL` | URL of Product Service | `http://product-service:8080` |
| `INVENTORY_SERVICE_URL` | URL of Inventory Service | `http://inventory-service:8080` |
| `ORDER_DB_HOST` / `ORDER_DB_PORT` | PostgreSQL address | `order-db` / `5432` |
| `ORDER_DB_NAME` / `ORDER_DB_USER` / `ORDER_DB_PASSWORD` | Database credentials | `<value>` |
| `KEYCLOAK_TOKEN_URI` | Token endpoint for service calls | `http://keycloak:8080/realms/ecommerce/protocol/openid-connect/token` |
| `ORDER_SERVICE_SECRET` | Keycloak client secret | `<secret>` |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI` | Token validation | as in Product Service |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL` | Kafka | as in Product Service |

### Inventory Service

| Variable Name | Description | Example Value |
|---|---|---|
| `INVENTORY_DB_HOST` / `INVENTORY_DB_PORT` | PostgreSQL address | `inventory-db` / `5432` |
| `INVENTORY_DB_NAME` / `INVENTORY_DB_USER` / `INVENTORY_DB_PASSWORD` | Database credentials | `<value>` |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI` | Token validation | as in Product Service |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL` | Kafka | as in Product Service |

### User Service

| Variable Name | Description | Example Value |
|---|---|---|
| `USER_DB_HOST` / `USER_DB_PORT` | PostgreSQL address | `user-db` / `5432` |
| `USER_DB_NAME` / `USER_DB_USER` / `USER_DB_PASSWORD` | Database credentials | `<value>` |
| `KEYCLOAK_TOKEN_URI` | Token endpoint | `http://keycloak:8080/realms/ecommerce/protocol/openid-connect/token` |
| `KEYCLOAK_ADMIN_URL` | Keycloak realm URL used to change email | `<keycloak-url>/realms/ecommerce` |
| `USER_SERVICE_SECRET` | Keycloak client secret | `<secret>` |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI` | Token validation | as in Product Service |

### Notification Service

| Variable Name | Description | Example Value |
|---|---|---|
| `NOTIFICATION_DB_HOST` / `NOTIFICATION_DB_PORT` | PostgreSQL address | `notification-db` / `5432` |
| `NOTIFICATION_DB_NAME` / `NOTIFICATION_DB_USER` / `NOTIFICATION_DB_PASSWORD` | Database credentials | `<value>` |
| `MAIL_HOST` | SMTP server host | `mailpit` |
| `MAIL_PORT` | SMTP server port | `1025` |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL` | Kafka | as in Product Service |

### API Gateway

| Variable Name | Description | Example Value |
|---|---|---|
| `PRODUCT_SERVICE_URL` | URL of Product Service | `http://product-service:8080` |
| `INVENTORY_SERVICE_URL` | URL of Inventory Service | `http://inventory-service:8080` |
| `ORDER_SERVICE_URL` | URL of Order Service | `http://order-service:8080` |
| `USER_SERVICE_URL` | URL of User Service | `http://user-service:8080` |
| `KEYCLOAK_ISSUER_URI` | Token issuer | `http://localhost:8180/realms/ecommerce` |
| `REDIS_HOST` | Redis for rate limiting | `gateway-redis` |
| `REDIS_PASSWORD` | Redis password | `<password>` |

## Example Workflow with curl

### 1. Get access token

```bash
curl -X POST http://localhost:8180/realms/ecommerce/protocol/openid-connect/token \
  -d "grant_type=password" \
  -d "client_id=ecommerce-dev" \
  -d "username=testuser" \
  -d "password=<TEST_USER_PASSWORD>"
```

Use `access_token` from the response as `<JWT_TOKEN>`. The token is short-lived: request a new one if you get `401 Unauthorized`.

### 2. Create and activate a product

```bash
curl -X POST http://localhost:8080/api/products \
  -H "Authorization: Bearer <JWT_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"name": "Sauvage", "brand": "Dior", "gender": "MEN", "scentFamilies": ["SPICY"], "mainImage": "https://example.com/sauvage.jpg", "variants": [{"sku": "DIOR-SAV-100", "volumeMl": 100, "price": 4500.00}]}'
```

New products are inactive. Take `id` from the response and activate the product:

```bash
curl -X POST http://localhost:8080/api/products/<PRODUCT_ID>/activate \
  -H "Authorization: Bearer <JWT_TOKEN>"
```

### 3. Add stock

A stock record with zero quantity is created automatically through Kafka.

```bash
curl -X POST http://localhost:8080/api/inventory/stock/DIOR-SAV-100/receipts \
  -H "Authorization: Bearer <JWT_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"quantity": 10}'
```

### 4. Place an order

```bash
curl -X POST http://localhost:8080/api/order \
  -H "Authorization: Bearer <JWT_TOKEN>" \
  -H "Idempotency-Key: demo-order-1" \
  -H "Content-Type: application/json" \
  -d '{"items": [{"sku": "DIOR-SAV-100", "quantity": 1}], "delivery": {"recipientName": "Test User", "recipientPhone": "+380501234567", "city": "Kharkiv", "address": "Sumska St, 1"}}'
```

### 5. Pay and receive notification

Payment is a stub available in the `dev` profile:

```bash
curl -X POST "http://localhost:8080/api/order/dev/<ORDER_ID>/payment?success=true" \
  -H "Authorization: Bearer <JWT_TOKEN>"
```

Notification Service sends the "order paid" email. Open it in Mailpit: http://localhost:8025

## Getting Started

> Make sure you have [Docker](https://www.docker.com/) and [Docker Compose](https://docs.docker.com/compose/) installed.

```bash
git clone https://github.com/al-potemkin/ecommerce-microservices
cd ecommerce-microservices
cp .env.example .env
```

Fill in `.env`. Set `KC_PUBLIC_URL=http://localhost:8180` and `KC_REALM=ecommerce`. Also add the variables that `.env.example` does not list yet:

```dotenv
NOTIFICATION_DB_NAME=
NOTIFICATION_DB_USER=
NOTIFICATION_DB_PASSWORD=
ELASTIC_VERSION=
ELASTIC_PASSWORD=
KIBANA_PASSWORD=
KIBANA_ENCRYPTION_KEY=
FILEBEAT_PASSWORD=
```

Then start everything:

```bash
docker compose up -d --build
```

To run the frontend, follow the instructions in [ZORIA](https://github.com/al-potemkin/zoria). It is served at http://localhost:5173 and calls the gateway on port 8080.

## API Documentation

Swagger documentation of the services is available through the API Gateway (`dev` profile):

[Swagger UI](http://localhost:8080/swagger-ui.html)