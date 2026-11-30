package com.sndbx.inventory.service;

import com.sndbx.inventory.dto.response.PageResponse;
import com.sndbx.inventory.dto.response.StockItemResponse;
import com.sndbx.inventory.entity.StockItem;
import com.sndbx.inventory.exception.StockBelowReservedException;
import com.sndbx.inventory.exception.StockItemNotFoundException;
import com.sndbx.inventory.mapper.StockItemMapper;
import com.sndbx.inventory.repository.StockItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;

@Slf4j
@Service
@RequiredArgsConstructor
public class StockService {

    private final StockAvailabilityTracker availabilityTracker;
    private final StockItemRepository repository;
    private final StockItemMapper mapper;

    @Transactional(readOnly = true)
    public PageResponse<StockItemResponse> getStockLevels(String productId, int page, int size) {
        log.info("Fetching stock levels: productId={}", productId);
        Pageable pageable = PageRequest.of(page, size, Sort.by(StockItem::getSku));
        Page<StockItem> items =
                productId == null
                        ? repository.findAll(pageable)
                        : repository.findByProductId(productId, pageable);
        return mapper.toPageResponse(items);
    }

    @Transactional(readOnly = true)
    public StockItemResponse getStockItemBySku(String sku) {
        log.info("Fetching stock item by SKU: {}", sku);
        return mapper.toResponse(findStockItemOrThrow(sku));
    }

    @Transactional
    public StockItemResponse replenishStock(String sku, int quantity) {
        log.info("Receiving stock shipment for SKU: {}, quantity: {}", sku, quantity);
        StockItem item = findStockItemOrThrow(sku);

        int availableBefore = StockAvailabilityTracker.calculateAvailableQuantity(item);
        item.setOnHand(item.getOnHand() + quantity);

        StockItem saved = repository.saveAndFlush(item);
        availabilityTracker.recordChange(saved, availableBefore);
        return mapper.toResponse(saved);
    }

    @Transactional
    public StockItemResponse recordStocktake(String sku, int onHand) {
        log.info("Recording stocktake for SKU: {}, onHand: {}", sku, onHand);
        StockItem item = findStockItemOrThrow(sku);
        if (onHand < item.getReserved()) {
            throw new StockBelowReservedException(sku, onHand, item.getReserved());
        }

        int availableBefore = StockAvailabilityTracker.calculateAvailableQuantity(item);
        item.setOnHand(onHand);

        StockItem saved = repository.saveAndFlush(item);
        availabilityTracker.recordChange(saved, availableBefore);
        return mapper.toResponse(saved);
    }

    @Transactional
    public int registerSkus(String productId, Collection<String> skus) {
        log.info("Registering stock items: productId={}, skuCount={}", productId, skus.size());
        return skus.stream()
                .mapToInt(sku -> repository.insertIfAbsent(sku, productId))
                .sum();
    }

    private StockItem findStockItemOrThrow(String sku) {
        return repository.findBySku(sku)
                .orElseThrow(() -> new StockItemNotFoundException(sku));
    }
}