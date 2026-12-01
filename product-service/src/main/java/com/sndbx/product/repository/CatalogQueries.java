package com.sndbx.product.repository;

import com.sndbx.product.controller.filter.CatalogFilter;
import org.bson.Document;
import org.bson.types.Decimal128;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

final class CatalogQueries {

    enum Facet {BRAND, GENDER, SCENT, VOLUME, PRICE, STOCK}

    private CatalogQueries() {
    }

    static Document productMatch(CatalogFilter filter, Facet excluded) {
        return productMatch(filter, excluded, false);
    }

    static Document productMatch(CatalogFilter filter, Facet excluded, boolean includeInactive) {
        Document match = new Document();
        if (!includeInactive) {
            match.append("active", true);
        }
        if (excluded != Facet.BRAND && !filter.brand().isEmpty()) {
            match.append("brand", new Document("$in", new ArrayList<>(filter.brand())));
        }
        if (excluded != Facet.GENDER && !filter.gender().isEmpty()) {
            match.append("gender", new Document("$in", names(filter.gender())));
        }
        if (excluded != Facet.SCENT && !filter.scent().isEmpty()) {
            match.append("scentFamilies", new Document("$in", names(filter.scent())));
        }
        Document variants = variantQuery(filter,
                excluded != Facet.VOLUME,
                excluded != Facet.PRICE,
                excluded != Facet.STOCK && filter.onlyInStock(),
                includeInactive);

        if (!variants.isEmpty()) {
            match.append("variants", new Document("$elemMatch", variants));
        }
        return match;
    }

    static Document variantQuery(CatalogFilter filter,
                                 boolean withVolume,
                                 boolean withPrice,
                                 boolean requireInStock) {
        return variantQuery(filter, withVolume, withPrice, requireInStock, false);
    }

    static Document variantQuery(CatalogFilter filter,
                                 boolean withVolume,
                                 boolean withPrice,
                                 boolean requireInStock,
                                 boolean includeInactive) {
        Document query = new Document();
        if (!includeInactive) {
            query.append("active", true);
        }
        if (requireInStock) {
            query.append("inStock", true);
        }
        if (withVolume && !filter.volume().isEmpty()) {
            query.append("volumeMl", new Document("$in", new ArrayList<>(filter.volume())));
        }
        if (withPrice) {
            Document price = priceRange(filter);
            if (!price.isEmpty()) {
                query.append("price", price);
            }
        }
        return query;
    }

    static Document matchedVariants(CatalogFilter filter, boolean includeInactive) {
        List<Document> conditions = new ArrayList<>();

        if (!includeInactive) {
            conditions.add(new Document("$eq", List.of("$$v.active", true)));
        }
        if (filter.onlyInStock()) {
            conditions.add(new Document("$eq", List.of("$$v.inStock", true)));
        }
        if (!filter.volume().isEmpty()) {
            conditions.add(new Document("$in",
                    List.of("$$v.volumeMl", new ArrayList<>(filter.volume()))));
        }
        if (filter.priceMin() != null) {
            conditions.add(new Document("$gte",
                    List.of("$$v.price", new Decimal128(filter.priceMin()))));
        }
        if (filter.priceMax() != null) {
            conditions.add(new Document("$lte",
                    List.of("$$v.price", new Decimal128(filter.priceMax()))));
        }

        Object condition = conditions.isEmpty()
                ? Boolean.TRUE
                : new Document("$and", conditions);

        return new Document("$filter", new Document("input", "$variants")
                .append("as", "v")
                .append("cond", condition));
    }

    static Document unwoundVariantMatch(CatalogFilter filter, boolean withVolume, boolean withPrice) {
        Document prefixed = new Document();
        variantQuery(filter, withVolume, withPrice, filter.onlyInStock())
                .forEach((key, value) -> prefixed.append("variants." + key, value));
        return prefixed;
    }

    private static Document priceRange(CatalogFilter filter) {
        Document price = new Document();
        if (filter.priceMin() != null) {
            price.append("$gte", new Decimal128(filter.priceMin()));
        }
        if (filter.priceMax() != null) {
            price.append("$lte", new Decimal128(filter.priceMax()));
        }
        return price;
    }

    private static List<String> names(Collection<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).toList();
    }
}