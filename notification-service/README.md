# notification-service

Emails customers when their order status changes. There is no REST API: the service reads a Kafka topic and sends email.

## How it works

```
order-service -> outbox -> order-events -> consumer -> notification (PENDING)
                                                           |
                                              scheduler -> SMTP -> SENT
```

The consumer only stores the notification in the database. The scheduler sends the emails.

| Event                   | Email subject (sent in Russian)       |
|-------------------------|---------------------------------------|
| `ORDER_PAID`            | Заказ оплачен (order paid)            |
| `ORDER_SHIPPED`         | Заказ отправлен (order shipped)       |
| `ORDER_RETURNED`        | Возврат подтверждён (return approved) |
| `ORDER_RETURN_REJECTED` | Возврат отклонён (return rejected)    |

All other event types are ignored. The customer is not told why a return was rejected.

## Notification statuses

| Status    | Meaning                            |
|-----------|------------------------------------|
| `PENDING` | waiting to be sent or retried      |
| `SENT`    | sent                               |
| `SKIPPED` | the event has no email address     |
| `FAILED`  | no more attempts, see `last_error` |

## Retries and errors

- Sending error: retried after 1, 2, 4 ... 64 minutes, 8 attempts in total, then `FAILED`.
- The email cannot be built (`MessagingException`): `FAILED` immediately.
- Event processing error in the consumer: retries from common-lib, then `order-events.DLT`. This DLT is shared with
  inventory-service.
- A redelivered event does not create a second notification (`event_id` is unique).

## Running

Set `NOTIFICATION_DB_PASSWORD` in `.env`.

```
docker compose up -d --build notification-service
```

| What             | Address                                 |
|------------------|-----------------------------------------|
| Health           | http://localhost:8086/actuator/health   |
| Mailpit (emails) | http://localhost:8025                   |
| PostgreSQL       | localhost:5437, database `notification` |

## Configuration

| Variable / property                                                                                                        | Purpose                  |
|----------------------------------------------------------------------------------------------------------------------------|--------------------------|
| `NOTIFICATION_DB_HOST`, `NOTIFICATION_DB_PORT`, `NOTIFICATION_DB_NAME`, `NOTIFICATION_DB_USER`, `NOTIFICATION_DB_PASSWORD` | database connection      |
| `KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL`                                                                           | Kafka                    |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_FROM`                                                                                      | SMTP                     |
| `app.notification.poll-interval`                                                                                           | scheduler interval (10s) |
| `app.notification.retry-delay`                                                                                             | base retry delay (1m)    |
| `app.notification.max-attempts`                                                                                            | attempt limit (8)        |

## Useful queries

Unsent notifications:

```sql
SELECT event_id, order_id, event_type, status, attempts, next_attempt_at, last_error
FROM notification
WHERE status IN ('PENDING', 'FAILED')
ORDER BY created_at;
```

Send again after fixing the cause:

```sql
UPDATE notification
SET status          = 'PENDING',
    attempts        = 0,
    next_attempt_at = now()
WHERE status = 'FAILED'
  AND payload IS NOT NULL;
```

## Verification

1. Create and pay for an order: the "order paid" email arrives.
2. Ship the order: the "order shipped" email arrives.
3. Request and approve a return: the "return approved" email arrives.
4. On another order, request and reject a return: the "return rejected" email arrives.
5. Stop Mailpit, change an order status, start Mailpit: the email is sent on a later attempt.

## Limitations

- Single instance only: two instances could send the same email twice.
- Delivery is at-least-once: a crash between sending and saving `SENT` can cause a duplicate.
- `payload` can only be read with the Avro schema version that wrote it. Before changing `order-event.avsc`, wait until
  all `PENDING` notifications are sent.
- Mailpit is for development only. A real SMTP server will need authentication and TLS.