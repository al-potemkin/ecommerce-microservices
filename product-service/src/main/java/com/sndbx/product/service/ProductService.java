package com.sndbx.product.service;

import com.sndbx.product.config.CacheConfig;
import com.sndbx.product.dto.request.CreateProductRequest;
import com.sndbx.product.dto.request.UpdateProductRequest;
import com.sndbx.product.dto.request.UpdateVariantRequest;
import com.sndbx.product.dto.request.VariantRequest;
import com.sndbx.product.dto.response.ProductResponse;
import com.sndbx.product.exception.EmptyUpdateException;
import com.sndbx.product.exception.NoActiveVariantsException;
import com.sndbx.product.exception.ProductNotFoundException;
import com.sndbx.product.exception.VariantNotFoundException;
import com.sndbx.product.mapper.ProductMapper;
import com.sndbx.product.model.Product;
import com.sndbx.product.model.Variant;
import com.sndbx.product.model.outbox.ProductEventType;
import com.sndbx.product.repository.ProductRepository;
import com.sndbx.product.utility.VariantValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductCardService productCardService;
    private final VariantValidator variantValidator;
    private final ProductRepository repository;
    private final OutboxRecorder outbox;
    private final ProductMapper mapper;

    @Transactional
    public ProductResponse create(CreateProductRequest request) {
        log.info("Creating product '{}' with {} variants", request.name(), request.variants().size());
        Product product = mapper.toEntity(request);
        variantValidator.checkNewProduct(product.getVariants());

        Product saved = repository.save(product);
        outbox.recordProductEvent(ProductEventType.PRODUCT_CREATED, saved, saved.getVariants());
        return mapper.toResponse(saved);
    }

    public ProductResponse getProductById(String productId, boolean manager) {
        return manager
                ? mapper.toResponse(findProductOrThrow(productId))
                : productCardService.publicCard(productId);
    }

    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUCT_CARD, key = "#id"),
            @CacheEvict(cacheNames = CacheConfig.FILTER_UNIVERSE, allEntries = true)
    })
    public ProductResponse update(String id, UpdateProductRequest request) {
        log.info("Updating product {}", id);
        Product product = findProductOrThrow(id);
        mapper.updateGeneral(request, product);
        return mapper.toResponse(repository.save(product));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUCT_CARD, key = "#id"),
            @CacheEvict(cacheNames = CacheConfig.FILTER_UNIVERSE, allEntries = true)
    })
    public void deactivate(String id) {
        log.info("Deactivating product {}", id);
        Product product = findProductOrThrow(id);
        if (product.isActive()) {
            product.setActive(false);
            product = repository.save(product);
            outbox.recordProductEvent(ProductEventType.PRODUCT_DEACTIVATED, product, product.getVariants());
        }
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUCT_CARD, key = "#id"),
            @CacheEvict(cacheNames = CacheConfig.FILTER_UNIVERSE, allEntries = true)
    })
    public ProductResponse activate(String id) {
        log.info("Activating product {}", id);
        Product product = findProductOrThrow(id);
        if (!hasActiveVariant(product.getVariants())) {
            throw new NoActiveVariantsException(id);
        }

        if (!product.isActive()) {
            product.setActive(true);
            product = repository.save(product);
            outbox.recordProductEvent(ProductEventType.PRODUCT_ACTIVATED, product, product.getVariants());
        }
        return mapper.toResponse(product);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUCT_CARD, key = "#id"),
            @CacheEvict(cacheNames = CacheConfig.FILTER_UNIVERSE, allEntries = true)
    })
    public ProductResponse addVariantToProduct(String id, VariantRequest request) {
        log.info("Adding variant with SKU {} to product {}", request.sku(), id);
        Product product = findProductOrThrow(id);
        Variant variant = mapper.toVariant(request);
        variantValidator.checkNewVariant(product, variant);

        List<Variant> allVariants = new ArrayList<>(product.getVariants());
        allVariants.add(variant);
        product.setVariants(allVariants);

        Product saved = repository.save(product);
        outbox.recordProductEvent(ProductEventType.VARIANT_ADDED, saved, List.of(variant));
        return mapper.toResponse(saved);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUCT_CARD, key = "#id"),
            @CacheEvict(cacheNames = CacheConfig.FILTER_UNIVERSE, allEntries = true)
    })
    public ProductResponse updateProductVariant(String id, String sku, UpdateVariantRequest request) {
        log.info("Updating variant with SKU {} for product {}", sku, id);
        if (request.price() == null && request.active() == null) {
            throw new EmptyUpdateException();
        }
        Product product = findProductOrThrow(id);

        List<Variant> variants = new ArrayList<>(product.getVariants());
        int index = findVariantIndexBySku(variants, sku);
        if (index < 0) {
            throw new VariantNotFoundException(id, sku);
        }

        Variant before = variants.get(index);
        Variant after = applyVariantUpdates(before, request);
        variants.set(index, after);
        product.setVariants(variants);

        boolean productWasActive = product.isActive();
        if (productWasActive && !hasActiveVariant(variants)) {
            product.setActive(false);
        }
        Product saved = repository.save(product);

        if (before.active() != after.active()) {
            outbox.recordProductEvent(after.active()
                    ? ProductEventType.VARIANT_ACTIVATED
                    : ProductEventType.VARIANT_DEACTIVATED, saved, List.of(after));
        }

        if (productWasActive && !saved.isActive()) {
            outbox.recordProductEvent(ProductEventType.PRODUCT_DEACTIVATED, saved, saved.getVariants());
        }
        return mapper.toResponse(saved);
    }

    private boolean hasActiveVariant(List<Variant> variants) {
        return variants.stream()
                .anyMatch(Variant::active);
    }

    @CacheEvict(cacheNames = CacheConfig.PRODUCT_CARD, key = "#result")
    public String setVariantStock(String sku, boolean inStock) {
        log.info("Updating stock status for SKU {} to inStock={}", sku, inStock);
        Product product = repository.findByVariantsSkuIn(Set.of(sku)).stream()
                .findFirst()
                .orElseThrow(() -> new VariantNotFoundException(sku));

        List<Variant> variants = new ArrayList<>(product.getVariants());
        for (int i = 0; i < variants.size(); i++) {
            Variant variant = variants.get(i);

            if (variant.sku().equals(sku) && variant.inStock() != inStock) {
                variants.set(i, variant.withInStock(inStock));
                product.setVariants(variants);
                repository.save(product);
                break;
            }
        }
        return product.getId();
    }

    private Product findProductOrThrow(String productId) {
        return repository.findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    }

    private Variant applyVariantUpdates(Variant current, UpdateVariantRequest request) {
        Variant result = current;
        if (request.price() != null) {
            result = result.withPrice(request.price());
        }
        if (request.active() != null) {
            result = result.withActive(request.active());
        }
        return result;
    }

    private int findVariantIndexBySku(List<Variant> variants, String sku) {
        for (int i = 0; i < variants.size(); i++) {
            if (variants.get(i).sku().equals(sku)) {
                return i;
            }
        }
        return -1;
    }
}