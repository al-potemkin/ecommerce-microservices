# Common Lib

Shared library for the servlet-based services (product, inventory, order, user, notification). It is not a service and has no `main`. Spring Boot auto-configuration activates everything when the jar is on the classpath, so a service only adds the dependency.

The api-gateway does not use it: it is reactive and has its own error handling.

## What it provides

| Area | Contents |
|---|---|
| Error format | `ApiProblem` (extends Spring's `ProblemDetail`), `ErrorCode`, `CommonErrorCode`, `ServiceException` |
| Error handling | `GlobalExceptionHandler`, `ApiProblemFactory` |
| Security | `KeycloakRealmRoleConverter`, `SecurityProblemHandler` |
| Kafka | Retry with exponential backoff and dead letter topics |
| OpenAPI | Keycloak security scheme, `ApiProblem` schema, standard error responses |

## Error format

Every error is `application/problem+json`:

```json
{
  "title": "Not Found",
  "status": 404,
  "detail": "The requested product was not found",
  "instance": "/api/products/123",
  "code": "PRODUCT_NOT_FOUND",
  "timestamp": "2026-12-09T10:15:30Z",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "source": "product-service",
  "errors": []
}
```

`errors[]` holds `{field, message}` pairs for validation problems. `traceId` comes from Micrometer Tracing and `source` is `spring.application.name`.

### Adding service errors

1. Create an enum that implements `ErrorCode` (status, title, default detail).
2. Create exceptions that extend `ServiceException` with one of these codes.
3. Throw them from services. `GlobalExceptionHandler` turns them into responses.

### Handled exceptions

| Exception | Result |
|---|---|
| `ServiceException` | status and code from its `ErrorCode` |
| Bean validation failures | `400 VALIDATION_FAILED` with `errors[]` |
| `OptimisticLockingFailureException` | `409 CONCURRENT_MODIFICATION` |
| Database unavailable | `503 SERVICE_UNAVAILABLE` |
| Authentication / access denied | `401 UNAUTHORIZED` / `403 FORBIDDEN` |
| Standard Spring MVC errors | matching 4xx from `CommonErrorCode` |
| Anything else | `500 INTERNAL_ERROR` (details only in the log) |

Server errors are logged at `ERROR`, client errors at `WARN`, with structured fields `error.code` and `http.response.status_code`.

To handle more exceptions, extend `GlobalExceptionHandler` in a `@RestControllerAdvice` and call `respond(...)`. Every service does this (`ProductExceptionHandler`, `OrderExceptionHandler`, ...).

## Security helpers

- `KeycloakRealmRoleConverter` maps `realm_access.roles` to `ROLE_<name>` authorities.
- `JwtAuthenticationConverter` bean uses that converter.
- `SecurityProblemHandler` is both the authentication entry point and the access denied handler. It sends security errors through the same exception handler, so 401 and 403 use the standard format.

Each service still defines its own `SecurityFilterChain` and wires these beans in.

## Kafka error handling

A `CommonErrorHandler` is registered for all `@KafkaListener` containers:

- A failed message is retried with exponential backoff.
- After the last retry it goes to `<topic>.DLT` and a log entry with `event.action=dlt_published` is written.
- Exceptions that cannot succeed on retry skip the retries: `DataIntegrityViolationException` always, plus any classes a service lists.

A service lists its own non-retryable exceptions by exposing a `KafkaNotRetryableExceptions` bean:

```java
@Bean
KafkaNotRetryableExceptions orderNotRetryable() {
    return () -> List.of(OrderNotFoundException.class);
}
```

Required properties:

| Property | Example |
|---|---|
| `app.kafka.retry.max-retries` | `3` |
| `app.kafka.retry.initial-interval-ms` | `1000` |
| `app.kafka.retry.multiplier` | `2.0` |
| `app.kafka.retry.max-interval-ms` | `10000` |

The `<topic>.DLT` topic must exist: services create it with a `NewTopic` bean.

## OpenAPI

Active only when `springdoc.api-docs.enabled=true` (the `dev` profile) and springdoc is on the classpath.

- Adds an OAuth2 authorization code scheme named `keycloak`.
- Sets the server to `/`, so Swagger UI calls go through the gateway.
- Adds the `ApiProblem` schema and a `default` error response to every operation.
- Adds `401` and `500` to secured operations, and `400` where there are parameters or a body.

| Property | Description |
|---|---|
| `app.openapi.auth-url` | Keycloak authorization endpoint |
| `app.openapi.token-url` | Keycloak token endpoint |
| `app.openapi.title` | API title, default `<service name> API` |
| `app.openapi.add-forbidden` | Also add `403`, default `false` |

Services can define their own `EndpointAccessResolver` bean to mark operations as `PUBLIC`, `TOKEN_OPTIONAL` or `SECURED`.

## Usage

Add the dependency:

```xml
<dependency>
    <groupId>com.sndbx</groupId>
    <artifactId>common-lib</artifactId>
    <version>0.0.1-SNAPSHOT</version>
</dependency>
```

The library is not published to a registry. Service Dockerfiles build it first with `mvn -f common-lib/pom.xml install` and the Docker build context is the repository root. For local runs outside Docker, run the same command once.

Spring Security, Kafka, Micrometer Tracing and springdoc are optional dependencies of the library. Each feature turns on only if the service has the matching library.

## Stack

Java 21, Spring Boot 4.1, Spring MVC, Spring Security (OAuth2 resource server), Spring Kafka, Micrometer Tracing, springdoc-openapi.