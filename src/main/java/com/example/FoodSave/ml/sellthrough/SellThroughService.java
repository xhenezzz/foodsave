package com.example.FoodSave.ml.sellthrough;

import com.example.FoodSave.auth.cfg.CurrentUser;
import com.example.FoodSave.business.entity.BusinessProfile;
import com.example.FoodSave.business.repo.BusinessProfileRepository;
import com.example.FoodSave.foodlisting.entity.FoodCategory;
import com.example.FoodSave.foodlisting.entity.FoodListing;
import com.example.FoodSave.foodlisting.repo.FoodListingRepository;
import com.example.FoodSave.order.entity.OrderStatus;
import com.example.FoodSave.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Keeps the sell-through model trained on the platform's own history and serves forecasts.
 * Retrains on start-up and every 30 minutes; a forecast never waits for training.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SellThroughService {
    /** Orders that took units off the shelf (cancelled and expired ones gave them back). */
    public static final List<OrderStatus> DEMAND_STATUSES = List.of(OrderStatus.RESERVED, OrderStatus.COMPLETED, OrderStatus.NO_SHOW);

    private final FoodListingRepository listingRepository;
    private final OrderRepository orderRepository;
    private final BusinessProfileRepository businessProfileRepository;

    private volatile SellThroughModel model = SellThroughModel.untrained();

    @Scheduled(initialDelay = 15_000, fixedDelay = 30 * 60_000)
    public void scheduledRetrain() {
        try {
            retrain();
        } catch (RuntimeException e) {
            log.warn("Sell-through model training failed, keeping the previous model", e);
        }
    }

    @Transactional(readOnly = true)
    public SellThroughModel.Status retrain() {
        LocalDateTime now = now();
        List<SellThroughModel.ClosedOffer> offers = closedOffers(now);
        SellThroughModel next = SellThroughModel.train(offers, now);
        model = next;
        SellThroughModel.Status status = next.status();
        log.info("Sell-through model: source={}, samples={}, cvAuc={}", status.source(), status.samples(), status.cvAuc());
        return status;
    }

    public SellThroughModel.Status status() {
        return model.status();
    }

    public SellThroughModel.Forecast forecast(SellThroughRequest request) {
        double original = request.originalPrice().doubleValue();
        double price = request.foodSavePrice().doubleValue();
        if (price >= original) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Цена FoodSave должна быть ниже обычной");
        }
        if (!request.pickupEnd().isAfter(request.pickupStart())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Окно выдачи должно заканчиваться позже начала");
        }
        UUID businessId = businessProfileRepository.findByUserId(CurrentUser.get().getId())
                .map(BusinessProfile::getId).orElse(null);
        FoodCategory category = request.category() == null ? FoodCategory.OTHER : request.category();
        return model.forecast(businessId, category, original, price, request.quantity(),
                request.pickupStart(), request.pickupEnd());
    }

    /** Offers whose pickup window is over: sold out if no units were left. */
    List<SellThroughModel.ClosedOffer> closedOffers(LocalDateTime now) {
        Map<UUID, Long> sold = new HashMap<>();
        for (Object[] row : orderRepository.soldUnitsByListing(DEMAND_STATUSES)) {
            sold.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        List<SellThroughModel.ClosedOffer> offers = new ArrayList<>();
        for (FoodListing listing : listingRepository.findClosedForTraining(now)) {
            int remaining = listing.getQuantity() == null ? 0 : listing.getQuantity();
            long initial = remaining + sold.getOrDefault(listing.getId(), 0L);
            if (initial <= 0 || listing.getOriginalPrice() == null || listing.getFoodSavePrice() == null) continue;
            offers.add(new SellThroughModel.ClosedOffer(
                    listing.getBusiness().getId(),
                    listing.getCategory() == null ? FoodCategory.OTHER : listing.getCategory(),
                    listing.getOriginalPrice().doubleValue(),
                    listing.getFoodSavePrice().doubleValue(),
                    (int) Math.min(initial, Integer.MAX_VALUE),
                    listing.getPickupStart(),
                    listing.getPickupEnd(),
                    remaining == 0));
        }
        return offers;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Almaty"));
    }
}
