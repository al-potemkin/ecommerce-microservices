package com.sndbx.notification.service;

import com.sndbx.notification.entity.Notification;
import com.sndbx.notification.entity.NotificationStatus;
import com.sndbx.notification.repository.NotificationRepository;
import com.sndbx.order.events.OrderEvent;
import com.sndbx.order.events.OrderEventType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository repository;

    private static final Set<OrderEventType> NOTIFIABLE = EnumSet.of(
            OrderEventType.ORDER_PAID,
            OrderEventType.ORDER_SHIPPED,
            OrderEventType.ORDER_RETURNED,
            OrderEventType.ORDER_RETURN_REJECTED
    );

    public void handleOrderNotificationEvent(OrderEvent event) {
        if (!NOTIFIABLE.contains(event.getType())) {
            return;
        }
        if (repository.existsById(event.getEventId())) {
            log.info("Duplicate event {}, ignoring", event.getEventId());
            return;
        }

        String email = event.getCustomerEmail();
        boolean hasEmail = email != null && !email.isBlank();

        repository.save(
                Notification.builder()
                        .eventId(event.getEventId())
                        .orderId(UUID.fromString(event.getOrderId()))
                        .eventType(event.getType().name())
                        .recipient(email)
                        .status(hasEmail ? NotificationStatus.PENDING : NotificationStatus.SKIPPED)
                        .payload(serialize(event))
                        .nextAttemptAt(Instant.now())
                        .createdAt(Instant.now())
                        .build()
        );
        log.info("Registered {} notification for order {}", event.getType(), event.getOrderId());
    }

    private byte[] serialize(OrderEvent event) {
        try {
            ByteBuffer buffer = event.toByteBuffer();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
