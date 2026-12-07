package com.sndbx.notification.service;

import com.sndbx.notification.entity.Notification;
import com.sndbx.notification.entity.NotificationStatus;
import com.sndbx.notification.repository.NotificationRepository;
import com.sndbx.order.events.OrderEvent;
import jakarta.mail.MessagingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDispatcher {

    private final NotificationRepository repository;
    private final EmailSender emailSender;
    private final ObjectMapper objectMapper;

    @Value("${app.notification.max-attempts}")
    private int maxAttempts;

    @Value("${app.notification.retry-delay}")
    private Duration retryDelay;

    private static final int BATCH_SIZE = 20;

    @Scheduled(fixedDelayString = "${app.notification.poll-interval}")
    public void dispatch() {
        repository.findDue(NotificationStatus.PENDING, Instant.now(), Limit.of(BATCH_SIZE))
                .forEach(this::send);
    }

    private void send(Notification notification) {
        notification.setAttempts(notification.getAttempts() + 1);
        try {
            OrderEvent event = objectMapper.readValue(notification.getPayload(), OrderEvent.class);

            emailSender.send(event);
            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(Instant.now());
            notification.setLastError(null);
            log.info("Sent notification {}", notification.getEventId());
        } catch (MessagingException e) {
            notification.setStatus(NotificationStatus.FAILED);
            saveError(notification, e);
        } catch (RuntimeException e) {
            if (notification.getAttempts() >= maxAttempts) {
                notification.setStatus(NotificationStatus.FAILED);
            } else {
                notification.setNextAttemptAt(
                        Instant.now().plus(retryDelay.multipliedBy(notification.getAttempts()))
                );
            }
            saveError(notification, e);
        }
        repository.save(notification);
    }

    private void saveError(Notification notification, Exception e) {
        notification.setLastError(e.getClass().getSimpleName());
        log.warn("Failed to send notification {}", notification.getEventId(), e);
    }
}
