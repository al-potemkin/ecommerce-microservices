package com.sndbx.order.service;

import com.sndbx.common.exception.data.ApiProblem;
import com.sndbx.order.client.InventoryClient;
import com.sndbx.order.client.ProductClient;
import com.sndbx.order.dto.client.ReservationItem;
import com.sndbx.order.dto.client.ReservationResponse;
import com.sndbx.order.dto.client.ReserveRequest;
import com.sndbx.order.dto.client.VariantInfo;
import com.sndbx.order.dto.request.CreateOrderRequest;
import com.sndbx.order.dto.request.DeliveryRequest;
import com.sndbx.order.dto.request.OrderItemRequest;
import com.sndbx.order.dto.response.OrderResponse;
import com.sndbx.order.dto.response.OrderSummaryResponse;
import com.sndbx.order.dto.response.PageResponse;
import com.sndbx.order.entity.Order;
import com.sndbx.order.entity.OrderItem;
import com.sndbx.order.entity.OrderStatus;
import com.sndbx.order.exception.InvalidOrderTransitionException;
import com.sndbx.order.exception.OrderItemsUnavailableException;
import com.sndbx.order.exception.OrderNotFoundException;
import com.sndbx.order.exception.ReservationAlreadyCommittedException;
import com.sndbx.order.exception.ReservationReleasedException;
import com.sndbx.order.exception.ReturnWindowExpiredException;
import com.sndbx.order.mapper.OrderMapper;
import com.sndbx.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final TransactionTemplate transactionTemplate;
    private final InventoryClient inventoryClient;
    private final ProductClient productClient;

    private final OrderRepository orderRepository;
    private final OutboxRecorder outboxRecorder;
    private final OrderMapper orderMapper;

    @Value("${app.order.return-window-days}")
    private int returnWindowDays;

    private static final Set<OrderStatus> PAID_OR_LATER = EnumSet.of(
            OrderStatus.PAID, OrderStatus.SHIPPED,
            OrderStatus.RETURN_REQUESTED, OrderStatus.RETURNED, OrderStatus.RETURN_REJECTED
    );


    /**
     * Намеренно без @Transactional: внутри есть HTTP-вызовы, держать ради них
     * соединение с БД нельзя. Сохранение выполняет сам репозиторий в своей транзакции.
     */
    public OrderResponse create(UUID userId, String customerEmail, String idempotencyKey, CreateOrderRequest request) {
        UUID orderId = createDeterministicOrderId(userId, idempotencyKey);
        log.info("Creating {} order for user: {}, idempotency key: {}", orderId, userId, idempotencyKey);

        Optional<Order> existingOrder = orderRepository.findWithItemsById(orderId);
        if (existingOrder.isPresent()) {
            log.info("Idempotent replay for order {}", orderId);
            return orderMapper.toResponse(existingOrder.get());
        }

        Map<String, Integer> requestedQuantities = aggregateQuantitiesBySku(request.items());
        Map<String, VariantInfo> variants = fetchAvailableVariants(requestedQuantities.keySet());

        ReservationResponse reservation = reserveItems(orderId, requestedQuantities);
        log.info("Reserved inventory for order {}, expires at: {}", orderId, reservation.expiresAt());

        Order order = buildOrder(orderId, userId, customerEmail, request.delivery(), requestedQuantities, variants, reservation.expiresAt());
        try {
            Order saved = transactionTemplate.execute(status -> {
                Order persisted = orderRepository.save(order);
                outboxRecorder.recordOrderEvent(persisted);
                return persisted;
            });
            OrderResponse response = orderMapper.toResponse(saved);
            log.info("Created order {} for user {}", orderId, userId);
            return response;
        } catch (DataIntegrityViolationException e) {
            log.info("Order {} was already created by a concurrent request, returning existing order", orderId);
            // параллельный запрос с тем же ключом успел сохранить заказ раньше
            return orderRepository.findWithItemsById(orderId)
                    .map(orderMapper::toResponse)
                    .orElseThrow(() -> e);
        }
    }

    public PageResponse<OrderSummaryResponse> listCustomerOrders(UUID userId, int page, int size) {
        Page<Order> result = orderRepository.findByUserId(
                userId,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, Order::getCreatedAt))
        );
        return new PageResponse<>(
                result.map(orderMapper::toSummary).getContent(),
                page, size, result.getTotalElements(), result.getTotalPages()
        );
    }

    public OrderResponse getCustomerOrder(UUID userId, UUID orderId) {
        log.debug("Fetching order {} for user: {}", orderId, userId);
        return orderRepository.findWithItemsById(orderId)
                .filter(order -> userId.equals(order.getUserId()))
                .map(orderMapper::toResponse)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    /**
     * Меняет статус заказа и проставляет время перехода.
     * Вызывается внутри транзакции вызывающего кода с управляемой сущностью:
     * изменения сохранит dirty checking, а @Version не даст двум параллельным
     * переходам перезаписать друг друга.
     */
    public void transitionTo(Order order, OrderStatus target) {
        OrderStatus currentStatus = order.getStatus();
        if (!currentStatus.canTransitionTo(target)) {
            throw new InvalidOrderTransitionException(order.getId(), currentStatus, target);
        }

        Instant now = Instant.now();
        switch (target) {
            case PAID -> order.setPaidAt(now);
            case SHIPPED -> order.setShippedAt(now);
            case RETURN_REQUESTED -> order.setReturnRequestedAt(now);
            case RETURN_REJECTED, RETURNED, CANCELLED, EXPIRED -> order.setFinishedAt(now);
            case AWAITING_PAYMENT -> {
            }
        }
        order.setStatus(target);
        outboxRecorder.recordOrderEvent(order);
        log.info("Order {} status changed: {} -> {}", order.getId(), currentStatus, target);
    }

    public void onPaymentSucceeded(UUID orderId) {
        log.info("Processing successful payment for order {}", orderId);
        Order order = findOrderOrThrow(orderId);

        if (PAID_OR_LATER.contains(order.getStatus())) {
            log.info("Order {} is already paid, ignoring duplicate payment event", orderId);
            return;
        }
        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new InvalidOrderTransitionException(orderId, order.getStatus(), OrderStatus.PAID);
        }
        try {
            inventoryClient.commit(orderId.toString());
        } catch (ReservationReleasedException e) {
            log.error("Order {} was paid but its reservation is already released, refund required", orderId);
            throw e;
        }
        changeStatus(orderId, OrderStatus.PAID);
        log.info("Payment confirmed and order {} marked as paid", orderId);
    }

    public void onPaymentFailed(UUID orderId) {
        log.info("Processing failed payment for order {}", orderId);
        Order order = findOrderOrThrow(orderId);

        if (order.getStatus() == OrderStatus.CANCELLED || order.getStatus() == OrderStatus.EXPIRED) {
            log.info("Order {} is already closed, ignoring payment failure event", orderId);
            return;
        }
        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new InvalidOrderTransitionException(orderId, order.getStatus(), OrderStatus.CANCELLED);
        }
        inventoryClient.release(orderId.toString());
        changeStatus(orderId, OrderStatus.CANCELLED);
        log.info("Payment failed, inventory released and order {} cancelled", orderId);
    }

    public OrderResponse cancelCustomerOrder(UUID userId, UUID orderId) {
        log.info("Cancelling order {} for user: {}", orderId, userId);
        Order order = orderRepository.findById(orderId)
                .filter(o -> userId.equals(o.getUserId()))
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        if (order.getStatus() != OrderStatus.CANCELLED) {
            if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
                throw new InvalidOrderTransitionException(orderId, order.getStatus(), OrderStatus.CANCELLED);
            }

            inventoryClient.release(orderId.toString());
            changeStatus(orderId, OrderStatus.CANCELLED);
        }
        return getCustomerOrder(userId, orderId);
    }

    public OrderResponse requestReturn(UUID userId, UUID orderId) {
        log.info("Requesting return for order {} by user: {}", orderId, userId);
        transactionTemplate.executeWithoutResult(s -> {
            Order order = orderRepository.findById(orderId)
                    .filter(o -> userId.equals(o.getUserId()))
                    .orElseThrow(() -> new OrderNotFoundException(orderId));

            if (order.getStatus() == OrderStatus.RETURN_REQUESTED) {
                log.info("Return already requested for order {}, ignoring duplicate request", orderId);
                return;
            }
            if (order.getStatus() == OrderStatus.SHIPPED
                    && order.getShippedAt().plus(Duration.ofDays(returnWindowDays)).isBefore(Instant.now())) {
                throw new ReturnWindowExpiredException(returnWindowDays);
            }
            transitionTo(order, OrderStatus.RETURN_REQUESTED);
        });
        return getCustomerOrder(userId, orderId);
    }

    public PageResponse<OrderSummaryResponse> listAllOrders(OrderStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, Order::getCreatedAt));
        Page<Order> result = status == null
                ? orderRepository.findAll(pageable)
                : orderRepository.findByStatus(status, pageable);
        return new PageResponse<>(
                result.map(orderMapper::toSummary).getContent(),
                page, size, result.getTotalElements(), result.getTotalPages()
        );
    }

    public OrderResponse getOrderForManager(UUID orderId) {
        log.debug("Fetching order {} for manager", orderId);
        return orderRepository.findWithItemsById(orderId)
                .map(orderMapper::toResponse)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    public OrderResponse shipOrder(UUID orderId) {
        log.info("Shipping order {}", orderId);
        return processOrderStatus(orderId, OrderStatus.SHIPPED);
    }

    public OrderResponse confirmReturn(UUID orderId) {
        log.info("Confirming return for order {}", orderId);
        return processOrderStatus(orderId, OrderStatus.RETURNED);
    }

    public OrderResponse rejectReturn(UUID orderId) {
        log.info("Reject return for order {}", orderId);
        return processOrderStatus(orderId, OrderStatus.RETURN_REJECTED);
    }

    private OrderResponse processOrderStatus(UUID orderId, OrderStatus status) {
        changeStatus(orderId, status);
        return getOrderForManager(orderId);
    }

    public void onReservationExpired(UUID orderId) {
        log.info("Processing reservation expiration for order {}", orderId);
        Order order = orderRepository.findById(orderId).orElse(null);

        if (order == null) {
            log.info("Reservation expired for unknown order {}, ignoring", orderId);
            return;
        }
        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            log.info("Reservation expired for order {} in status {}, ignoring", orderId, order.getStatus());
            return;
        }
        changeStatus(orderId, OrderStatus.EXPIRED);
        log.info("Order {} expired", orderId);
    }

    private Order findOrderOrThrow(UUID orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    private void changeStatus(UUID orderId, OrderStatus target) {
        transactionTemplate.executeWithoutResult(status -> transitionTo(findOrderOrThrow(orderId), target));
    }

    private UUID createDeterministicOrderId(UUID userId, String idempotencyKey) {
        return userId == null || idempotencyKey == null
                ? UUID.randomUUID()
                : UUID.nameUUIDFromBytes((userId + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8));
    }

    private Map<String, Integer> aggregateQuantitiesBySku(List<OrderItemRequest> items) {
        return items.stream()
                .collect(Collectors.toMap(
                        OrderItemRequest::sku,
                        OrderItemRequest::quantity,
                        Integer::sum,
                        TreeMap::new
                ));
    }

    private Map<String, VariantInfo> fetchAvailableVariants(Set<String> skus) {
        log.debug("Fetching product variants for {} SKUs", skus.size());
        Map<String, VariantInfo> stockItemsBySku = productClient.getVariantsBySkus(skus).stream()
                .collect(Collectors.toMap(VariantInfo::sku, Function.identity()));

        List<ApiProblem.FieldError> problems = new ArrayList<>();
        for (String sku : skus) {
            VariantInfo variant = stockItemsBySku.get(sku);
            if (variant == null) {
                problems.add(new ApiProblem.FieldError(sku, "not found"));
            } else if (!variant.active()) {
                problems.add(new ApiProblem.FieldError(sku, "not available"));
            }
        }
        if (!problems.isEmpty()) {
            throw new OrderItemsUnavailableException(problems);
        }
        return stockItemsBySku;
    }

    private ReservationResponse reserveItems(UUID orderId, Map<String, Integer> requested) {
        log.info("Requesting inventory reservation for order {} with {} SKUs", orderId, requested.size());
        List<ReservationItem> items = requested.entrySet().stream()
                .map(entry -> new ReservationItem(entry.getKey(), entry.getValue()))
                .toList();

        ReservationResponse reservation = inventoryClient.reserve(new ReserveRequest(orderId.toString(), items));
        switch (reservation.status()) {
            case RESERVED -> {
            }
            case RELEASED -> throw new ReservationReleasedException(
                    "The reservation for this Idempotency-Key has expired, retry with a new key"
            );
            case COMMITTED -> throw new ReservationAlreadyCommittedException(
                    "The reservation for this Idempotency-Key is already committed, retry with a new key"
            );
        }
        return reservation;
    }

    private Order buildOrder(UUID orderId, UUID userId, String customerEmail, DeliveryRequest delivery,
                             Map<String, Integer> requested,
                             Map<String, VariantInfo> variants,
                             Instant expiresAt) {
        Order order = Order.builder()
                .id(orderId)
                .userId(userId)
                .customerEmail(customerEmail)
                .status(OrderStatus.AWAITING_PAYMENT)
                .expiresAt(expiresAt)
                .build();
        orderMapper.applyDelivery(delivery, order);

        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            OrderItem item = orderMapper.toItem(variants.get(entry.getKey()), entry.getValue());
            order.addItem(item);

            total = total.add(item.getUnitPrice()
                    .multiply(BigDecimal.valueOf(item.getQuantity())));
        }
        order.setTotalAmount(total.setScale(2, RoundingMode.HALF_UP));
        return order;
    }
}