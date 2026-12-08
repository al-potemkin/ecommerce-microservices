package com.sndbx.order.dto.payload;

import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record OrderEventItem(String sku, int quantity, BigDecimal unitPrice, String productName, int volumeMl) {
}
