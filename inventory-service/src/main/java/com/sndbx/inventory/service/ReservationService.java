package com.sndbx.inventory.service;

import com.sndbx.common.exception.data.ApiProblem;
import com.sndbx.common.exception.data.CommonErrorCode;
import com.sndbx.inventory.dto.request.ReservationItemRequest;
import com.sndbx.inventory.dto.request.ReserveRequest;
import com.sndbx.inventory.dto.response.ReservationResponse;
import com.sndbx.inventory.entity.Reservation;
import com.sndbx.inventory.entity.ReservationStatus;
import com.sndbx.inventory.entity.StockItem;
import com.sndbx.inventory.exception.InsufficientStockException;
import com.sndbx.inventory.exception.ReservationConflictException;
import com.sndbx.inventory.exception.ReservationNotFoundException;
import com.sndbx.inventory.exception.StockItemNotFoundException;
import com.sndbx.inventory.exception.config.InventoryErrorCode;
import com.sndbx.inventory.mapper.ReservationMapper;
import com.sndbx.inventory.repository.ReservationRepository;
import com.sndbx.inventory.repository.StockItemRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ReservationService {

    private final StockAvailabilityTracker availabilityTracker;
    private final ReservationRepository reservationRepository;
    private final StockItemRepository stockRepository;
    private final ReservationMapper reservationMapper;
    private final OutboxRecorder outboxRecorder;
    private final Duration ttl;

    public ReservationService(StockAvailabilityTracker availabilityTracker,
                              ReservationRepository reservationRepository,
                              StockItemRepository stockRepository,
                              ReservationMapper reservationMapper,
                              OutboxRecorder outboxRecorder,
                              @Value("${app.reservation.ttl-minutes:15}") long ttlMinutes) {
        this.availabilityTracker = availabilityTracker;
        this.reservationRepository = reservationRepository;
        this.stockRepository = stockRepository;
        this.reservationMapper = reservationMapper;
        this.outboxRecorder = outboxRecorder;
        this.ttl = Duration.ofMinutes(ttlMinutes);
    }

    @Transactional
    public ReservationResponse reserve(ReserveRequest request) {
        log.info("Received product reservation request: {}", request);
        Map<String, Integer> requestedQuantities = aggregateQuantitiesBySku(request.items());
        List<StockItem> lockedStockItems = stockRepository.lockStockItemsBySkus(requestedQuantities.keySet());
        List<Reservation> existingReservations = reservationRepository.findByOrderId(request.orderId());
        if (!existingReservations.isEmpty()) {
            return reservationMapper.toResponse(request.orderId(), existingReservations);
        }

        Map<String, StockItem> stockItemsBySku = lockedStockItems.stream()
                .collect(Collectors.toMap(StockItem::getSku, Function.identity()));

        validateStockAvailability(requestedQuantities, stockItemsBySku);

        Instant reservationExpiresAt = Instant.now().plus(ttl);
        List<Reservation> reservationsToCreate = requestedQuantities.entrySet().stream()
                .map(entry -> buildReservation(request.orderId(), stockItemsBySku.get(entry.getKey()), entry.getValue(), reservationExpiresAt))
                .toList();

        reservationRepository.saveAll(reservationsToCreate);
        return reservationMapper.toResponse(request.orderId(), reservationsToCreate);
    }

    private Reservation buildReservation(String orderId, StockItem item, int quantity, Instant reservationExpiresAt) {
        int availableBefore = StockAvailabilityTracker.calculateAvailableQuantity(item);
        item.setReserved(item.getReserved() + quantity);
        availabilityTracker.recordChange(item, availableBefore);

        return Reservation.builder()
                .orderId(orderId)
                .stockItem(item)
                .quantity(quantity)
                .status(ReservationStatus.RESERVED)
                .expiresAt(reservationExpiresAt)
                .build();
    }

    private void validateStockAvailability(Map<String, Integer> requestedQuantities, Map<String, StockItem> stockItemsBySku) {
        List<String> missingProductSkus = requestedQuantities.keySet().stream()
                .filter(sku -> !stockItemsBySku.containsKey(sku))
                .toList();
        if (!missingProductSkus.isEmpty()) {
            throw new StockItemNotFoundException(missingProductSkus);
        }

        List<ApiProblem.FieldError> shortages = new ArrayList<>();
        requestedQuantities.forEach((sku, quantity) -> {
            int available = StockAvailabilityTracker.calculateAvailableQuantity(stockItemsBySku.get(sku));
            if (available < quantity) {
                shortages.add(new ApiProblem.FieldError(sku, "requested: %d, available: %d".formatted(quantity, available)));
            }
        });
        if (!shortages.isEmpty()) {
            throw new InsufficientStockException(shortages);
        }
    }

    @Transactional
    public ReservationResponse commit(String orderId) {
        log.info("Committing reservation for order {}", orderId);
        stockRepository.lockStockItemsByOrderId(orderId);
        List<Reservation> reservations = findReservationsOrThrow(orderId);

        switch (reservations.getFirst().getStatus()) {
            case COMMITTED, RETURNED -> {
                return reservationMapper.toResponse(orderId, reservations);
            }
            case RELEASED -> throw new ReservationConflictException(
                    InventoryErrorCode.RESERVATION_RELEASED,
                    "Reservation for order " + orderId + " was released or expired and cannot be committed"
            );
            case RESERVED -> commitReservations(reservations);
        }
        return reservationMapper.toResponse(orderId, reservations);
    }

    private static void commitReservations(List<Reservation> reservations) {
        for (Reservation reservation : reservations) {
            StockItem item = reservation.getStockItem();
            int quantity = reservation.getQuantity();

            item.setOnHand(item.getOnHand() - quantity);
            item.setReserved(item.getReserved() - quantity);
            reservation.setStatus(ReservationStatus.COMMITTED);
        }
    }

    @Transactional
    public ReservationResponse release(String orderId) {
        log.info("Releasing reservation for order {}", orderId);
        stockRepository.lockStockItemsByOrderId(orderId);
        List<Reservation> reservations = findReservationsOrThrow(orderId);

        switch (reservations.getFirst().getStatus()) {
            case RELEASED -> {
                return reservationMapper.toResponse(orderId, reservations);
            }
            case COMMITTED, RETURNED -> throw new ReservationConflictException(
                    InventoryErrorCode.RESERVATION_ALREADY_COMMITTED,
                    "Reservation for order " + orderId + " is already committed and cannot be released"
            );
            case RESERVED -> releaseReservations(reservations);
        }
        return reservationMapper.toResponse(orderId, reservations);
    }

    private void releaseReservations(List<Reservation> reservations) {
        for (Reservation reservation : reservations) {
            StockItem item = reservation.getStockItem();
            int availableBefore = StockAvailabilityTracker.calculateAvailableQuantity(item);

            item.setReserved(item.getReserved() - reservation.getQuantity());
            reservation.setStatus(ReservationStatus.RELEASED);
            availabilityTracker.recordChange(item, availableBefore);
        }
    }

    @Transactional
    public void returnToStock(String orderId) {
        log.info("Returning stock to inventory for order {}", orderId);
        stockRepository.lockStockItemsByOrderId(orderId);
        List<Reservation> reservations = findReservationsOrThrow(orderId);

        switch (reservations.getFirst().getStatus()) {
            case RETURNED -> {
            }
            case RESERVED, RELEASED -> throw new ReservationConflictException(
                    CommonErrorCode.CONFLICT,
                    "Order " + orderId + " was not committed, nothing to return to stock"
            );
            case COMMITTED -> returnReservations(reservations);
        }
    }

    private void returnReservations(List<Reservation> reservations) {
        for (Reservation reservation : reservations) {
            StockItem item = reservation.getStockItem();
            int availableBefore = StockAvailabilityTracker.calculateAvailableQuantity(item);

            item.setOnHand(item.getOnHand() + reservation.getQuantity());
            reservation.setStatus(ReservationStatus.RETURNED);
            availabilityTracker.recordChange(item, availableBefore);
        }
    }

    @Transactional
    public void expire(String orderId) {
        stockRepository.lockStockItemsByOrderId(orderId);

        boolean stillReserved = reservationRepository.existsByOrderIdAndStatus(orderId, ReservationStatus.RESERVED);
        release(orderId);
        if (stillReserved) {
            outboxRecorder.recordReservationExpired(orderId);
        }
    }

    @Transactional(readOnly = true)
    public ReservationResponse getOrderReservations(String orderId) {
        log.info("Fetching reservations for order: {}", orderId);
        return reservationMapper.toResponse(orderId, findReservationsOrThrow(orderId));
    }

    private List<Reservation> findReservationsOrThrow(String orderId) {
        List<Reservation> reservations = reservationRepository.findByOrderId(orderId);
        if (reservations.isEmpty()) {
            throw new ReservationNotFoundException(orderId);
        }
        return reservations;
    }

    private Map<String, Integer> aggregateQuantitiesBySku(List<ReservationItemRequest> items) {
        return items.stream()
                .collect(Collectors.toMap(
                        ReservationItemRequest::sku,
                        ReservationItemRequest::quantity,
                        Integer::sum,
                        TreeMap::new
                ));
    }
}