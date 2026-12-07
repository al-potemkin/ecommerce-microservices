package com.sndbx.notification.lisener;

import com.sndbx.notification.service.NotificationService;
import com.sndbx.order.events.OrderEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OrderEventListener {

    private final NotificationService notificationService;

    @KafkaListener(topics = "${app.kafka.topics.order-events}")
    public void onOrderEvent(OrderEvent event) {
        notificationService.handleOrderNotificationEvent(event);
    }
}
