package com.sndbx.inventory.service;

import com.sndbx.inventory.entity.StockItem;
import com.sndbx.inventory.entity.outbox.StockEventType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StockAvailabilityTracker {

    private final OutboxRecorder outboxRecorder;

    public static int calculateAvailableQuantity(StockItem item) {
        return item.getOnHand() - item.getReserved();
    }

    public void recordChange(StockItem item, int availableBefore) {
        int availableAfter = calculateAvailableQuantity(item);
        if (availableBefore <= 0 && availableAfter > 0) {
            outboxRecorder.recordStockAvailabilityChanged(StockEventType.SKU_IN_STOCK, item.getSku());
        } else if (availableBefore > 0 && availableAfter <= 0) {
            outboxRecorder.recordStockAvailabilityChanged(StockEventType.SKU_OUT_OF_STOCK, item.getSku());
        }
    }
}