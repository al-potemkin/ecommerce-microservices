package com.sndbx.inventory.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.sndbx.inventory.config.KafkaTopicConfig;
import com.sndbx.inventory.dto.payload.InventoryEventPayload;
import com.sndbx.inventory.dto.payload.ReservationEventPayload;
import com.sndbx.inventory.entity.outbox.OutboxEvent;
import com.sndbx.inventory.entity.outbox.OutboxStatus;
import com.sndbx.inventory.entity.outbox.StockEventType;
import com.sndbx.inventory.mapper.EventAvroMapper;
import com.sndbx.inventory.repository.OutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private static final int BATCH_SIZE = 100;
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final OutboxRepository repository;
    private final EventAvroMapper avroMapper;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> batch = repository.lockPending(BATCH_SIZE);
        for (OutboxEvent event : batch) {
            if (!send(event)) {
                return;
            }
        }
    }

    private boolean send(OutboxEvent event) {
        event.setAttempts(event.getAttempts() + 1);

        try {
            String topic = resolveTopic(event.getType());
            Object message = toAvroMessage(event);

            kafkaTemplate.send(topic, event.getAggregateId(), message)
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            event.setStatus(OutboxStatus.SENT);
            event.setSentAt(Instant.now());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("Outbox event {} ({}) was not sent, will retry: {}", event.getEventId(), event.getType(), e.toString());
            return false;
        }
    }

    private String resolveTopic(StockEventType eventType) {
        return eventType == StockEventType.RESERVATION_EXPIRED
                ? KafkaTopicConfig.RESERVATION_EVENTS
                : KafkaTopicConfig.INVENTORY_EVENTS;
    }

    private Object toAvroMessage(OutboxEvent event) throws JsonProcessingException {
        if (event.getType() == StockEventType.RESERVATION_EXPIRED) {
            return avroMapper.toAvro(
                    objectMapper.readValue(event.getPayload(), ReservationEventPayload.class)
            );
        }

        return avroMapper.toAvro(
                objectMapper.readValue(event.getPayload(), InventoryEventPayload.class)
        );
    }
}
