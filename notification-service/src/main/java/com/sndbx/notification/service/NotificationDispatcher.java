package com.sndbx.notification.service;

import com.sndbx.notification.entity.Notification;
import com.sndbx.notification.entity.NotificationStatus;
import com.sndbx.notification.repository.NotificationRepository;
import com.sndbx.order.events.OrderEvent;
import jakarta.mail.MessagingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDispatcher {

    private final NotificationRepository repository;
    private final EmailSender emailSender;

    @Value("${app.notification.max-attempts}")
    private int maxAttempts;

    @Value("${app.notification.retry-delay}")
    private Duration retryDelay;

    @Scheduled(fixedDelayString = "${app.notification.poll-interval}")
    public void dispatch() {
        repository.findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
                        NotificationStatus.PENDING, Instant.now())
                .forEach(this::send);
    }

    private void send(Notification notification) {
        notification.setAttempts(notification.getAttempts() + 1);
        try {
            OrderEvent event = OrderEvent.fromByteBuffer(ByteBuffer.wrap(notification.getPayload()));
            emailSender.send(event);
            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(Instant.now());
            notification.setLastError(null);
            log.info("Sent notification {}", notification.getEventId());
        } catch (MessagingException e) {
            // письмо не собрать (например, неверный адрес): повтор не поможет
            notification.setStatus(NotificationStatus.FAILED);
            saveError(notification, e);
        } catch (IOException | RuntimeException e) {
            if (notification.getAttempts() >= maxAttempts) {
                notification.setStatus(NotificationStatus.FAILED);
            } else {
                // задержка растёт: 1, 2, 4, 8... интервалов
                long factor = 1L << (notification.getAttempts() - 1);
                notification.setNextAttemptAt(Instant.now().plus(retryDelay.multipliedBy(factor)));
            }
            saveError(notification, e);
        }
        repository.save(notification);
    }

    private void saveError(Notification notification, Exception e) {
        String error = String.valueOf(e.getMessage());
        notification.setLastError(error.substring(0, Math.min(error.length(), 1000)));
        log.warn("Failed to send notification {}: {}", notification.getEventId(), error);
    }
}
