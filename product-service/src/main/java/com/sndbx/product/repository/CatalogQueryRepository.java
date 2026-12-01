package com.sndbx.product.repository;

import com.mongodb.client.MongoCollection;
import com.sndbx.product.controller.filter.CatalogFilter;
import com.sndbx.product.dto.CatalogSort;
import com.sndbx.product.model.CatalogItemView;
import com.sndbx.product.model.Product;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class CatalogQueryRepository {

    private final MongoTemplate mongoTemplate;

    public Page<CatalogItemView> search(CatalogFilter filter, boolean includeInactive) {
        String collectionName = mongoTemplate.getCollectionName(Product.class);
        MongoCollection<Document> productCollection = mongoTemplate.getCollection(collectionName);

        PageRequest pageRequest = PageRequest.of(filter.page(), filter.size());

        Document match = CatalogQueries.productMatch(filter, null, includeInactive);
        long total = productCollection.countDocuments(match);
        if (total == 0) {
            return Page.empty(pageRequest);
        }

        List<CatalogItemView> items = productCollection.aggregate(pipeline(filter, match, includeInactive)).into(new ArrayList<>())
                .stream()
                .map(document -> mongoTemplate.getConverter().read(CatalogItemView.class, document))
                .toList();
        return new PageImpl<>(items, pageRequest, total);
    }

    private List<Document> pipeline(CatalogFilter filter, Document match, boolean includeInactive) {
        boolean computeBeforePaging = filter.sort() == CatalogSort.PRICE_ASC
                || filter.sort() == CatalogSort.PRICE_DESC
                || !filter.onlyInStock();

        List<Document> page = List.of(
                sortStage(filter, includeInactive),
                new Document("$skip", (long) filter.page() * filter.size()),
                new Document("$limit", filter.size())
        );

        List<Document> stages = new ArrayList<>();
        stages.add(new Document("$match", match));

        if (computeBeforePaging) {
            stages.addAll(computeVariants(filter, includeInactive));
            stages.addAll(page);
        } else {
            stages.addAll(page);
            stages.addAll(computeVariants(filter, includeInactive));
        }

        stages.add(new Document("$project", new Document("name", 1)
                .append("brand", 1)
                .append("gender", 1)
                .append("mainImage", 1)
                .append("active", 1)
                .append("matchedVariants", 1)
                .append("minPrice", 1)
                .append("inStock", 1)));
        return stages;
    }

    private List<Document> computeVariants(CatalogFilter filter, boolean includeInactive) {
        return List.of(
                new Document("$addFields",
                        new Document("matchedVariants", CatalogQueries.matchedVariants(filter, includeInactive))),
                new Document("$addFields",
                        new Document("minPrice", new Document("$min", "$matchedVariants.price"))
                                .append("inStock", new Document("$in", List.of(true, "$matchedVariants.inStock"))))
        );
    }

    private Document sortStage(CatalogFilter filter, boolean includeInactive) {
        Document order = new Document();
        if (includeInactive) {
            order.append("active", -1);
        }
        if (!filter.onlyInStock()) {
            order.append("inStock", -1);
        }

        switch (filter.sort()) {
            case NEWEST -> order.append("createdAt", -1);
            case PRICE_ASC -> order.append("minPrice", 1);
            case PRICE_DESC -> order.append("minPrice", -1);
            case NAME -> order.append("name", 1);
        }
        return new Document("$sort", order.append("_id", 1));
    }
}