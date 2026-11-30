package com.sndbx.inventory.controller;

import com.sndbx.inventory.controller.openapi.StockApi;
import com.sndbx.inventory.dto.request.ReceiveStockRequest;
import com.sndbx.inventory.dto.request.SetOnHandRequest;
import com.sndbx.inventory.dto.response.PageResponse;
import com.sndbx.inventory.dto.response.StockItemResponse;
import com.sndbx.inventory.service.StockService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory/stock")
@RequiredArgsConstructor
public class StockController implements StockApi {

    private final StockService stockService;

    @Override
    public PageResponse<StockItemResponse> list(String productId, int page, int size) {
        return stockService.getStockLevels(productId, page, size);
    }

    @Override
    public StockItemResponse get(String sku) {
        return stockService.getStockItemBySku(sku);
    }

    @Override
    public StockItemResponse restock(String sku, ReceiveStockRequest request) {
        return stockService.replenishStock(sku, request.quantity());
    }

    @Override
    public StockItemResponse setOnHand(String sku, SetOnHandRequest request) {
        return stockService.recordStocktake(sku, request.onHand());
    }
}