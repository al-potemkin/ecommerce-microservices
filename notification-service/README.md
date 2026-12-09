# Notification Service

Emails customers when their order status changes. Spring Boot, PostgreSQL, Flyway, Kafka, Thymeleaf. No REST API.

## How it works

1. Consumes `order-events`.
2. Saves a notification as `PENDING`.
3. A scheduler sends due emails every 10 seconds.

| Event                   | Email subject (in Russian) |
|-------------------------|----------------------------|
| `ORDER_PAID`            | Заказ оплачен              |
| `ORDER_SHIPPED`         | Заказ отправлен            |
| `ORDER_RETURNED`        | Возврат подтверждён        |
| `ORDER_RETURN_REJECTED` | Возврат отклонён           |

Other events are ignored. A repeated event does not create a second notification.

## Statuses and retries

| Status    | Meaning                        |
|-----------|--------------------------------|
| `PENDING` | waiting to be sent or retried  |
| `SENT`    | sent                           |
| `SKIPPED` | the event has no email address |
| `FAILED`  | no more attempts               |

A sending error is retried with a growing delay (1, 2, 3 ... minutes), 8 attempts in total. An email that cannot be
built fails immediately. Messages the consumer cannot process go to `order-events.DLT`.

## Configuration

| Variable                                                                                                                   | Description                            |
|----------------------------------------------------------------------------------------------------------------------------|----------------------------------------|
| `NOTIFICATION_DB_HOST`, `NOTIFICATION_DB_PORT`, `NOTIFICATION_DB_NAME`, `NOTIFICATION_DB_USER`, `NOTIFICATION_DB_PASSWORD` | PostgreSQL                             |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL`                                                                           | Kafka                                  |
| `MAIL_HOST`, `MAIL_PORT`                                                                                                   | SMTP server                            |
| `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_SMTP_AUTH`, `MAIL_STARTTLS`                                                        | SMTP authentication, off by default    |
| `MAIL_FROM`                                                                                                                | Sender, default `no-reply@zoria.local` |