package com.sndbx.common.kafka;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

import java.util.LinkedHashMap;
import java.util.Map;

@AutoConfiguration
@ConditionalOnClass(KafkaTemplate.class)
public class CommonKafkaAutoConfiguration {
    private static final Logger log = LoggerFactory.getLogger(CommonKafkaAutoConfiguration.class);
    private static final String DLT_SUFFIX = ".DLT";

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    CommonErrorHandler commonKafkaErrorHandler(
            KafkaTemplate<String, Object> avroTemplate,
            ObjectProvider<KafkaNotRetryableExceptions> notRetryable,
            @Value("${app.kafka.retry.max-retries}") int maxRetries,
            @Value("${app.kafka.retry.initial-interval-ms}") long initialIntervalMs,
            @Value("${app.kafka.retry.multiplier}") double multiplier,
            @Value("${app.kafka.retry.max-interval-ms}") long maxIntervalMs
    ) {
        // Same producer settings, but raw bytes: for messages that could not be deserialized
        KafkaTemplate<String, Object> bytesTemplate = new KafkaTemplate<>(
                avroTemplate.getProducerFactory().copyWithConfigurationOverride(
                        Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class)));

        // Order matters: the first class the value is assignable to wins
        Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
        templates.put(byte[].class, bytesTemplate);
        templates.put(Object.class, avroTemplate);

        // Partition -1: let the producer choose, so DLT does not need as many partitions as the source topic
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(templates,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, -1));

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(maxRetries);
        backOff.setInitialInterval(initialIntervalMs);
        backOff.setMultiplier(multiplier);
        backOff.setMaxInterval(maxIntervalMs);

        // After the message is published to DLT, write one ERROR with a stable marker (Kibana rule watches it)
        ConsumerAwareRecordRecoverer loggingRecoverer = (record, consumer, ex) -> {
            recoverer.accept(record, consumer, ex);
            Throwable root = NestedExceptionUtils.getMostSpecificCause(ex);
            log.atError()
                    .addKeyValue("event.action", "dlt_published")
                    .addKeyValue("kafka.topic", record.topic())
                    .addKeyValue("kafka.partition", record.partition())
                    .addKeyValue("kafka.offset", record.offset())
                    .addKeyValue("kafka.key", String.valueOf(record.key()))
                    .setCause(ex)
                    .log("Message {}-{}@{} sent to {}{}: {}: {}",
                            record.topic(), record.partition(), record.offset(),
                            record.topic(), DLT_SUFFIX,
                            root.getClass().getSimpleName(), root.getMessage());
        };

        DefaultErrorHandler handler = new DefaultErrorHandler(loggingRecoverer, backOff);
        handler.addNotRetryableExceptions(DataIntegrityViolationException.class);
        notRetryable.orderedStream()
                .flatMap(p -> p.classes().stream())
                .forEach(c -> handler.addNotRetryableExceptions(c));
        return handler;
    }
}
