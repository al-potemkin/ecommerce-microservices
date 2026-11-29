package com.sndbx.product.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sndbx.product.model.Gender;

import java.math.BigDecimal;
import java.util.List;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL;

public record CatalogItemResponse(
        String id,
        String name,
        String brand,
        Gender gender,
        String mainImage,
        BigDecimal minPrice,
        List<Integer> volumes,
        boolean inStock,
        @JsonInclude(NON_NULL) Boolean active
) {
}