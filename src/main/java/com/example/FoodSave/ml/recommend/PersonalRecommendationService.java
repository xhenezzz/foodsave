package com.example.FoodSave.ml.recommend;

import com.example.FoodSave.auth.cfg.CurrentUser;
import com.example.FoodSave.foodlisting.dto.FoodListingResponse;
import com.example.FoodSave.foodlisting.entity.FoodCategory;
import com.example.FoodSave.foodlisting.entity.FoodListing;
import com.example.FoodSave.foodlisting.repo.FoodListingRepository;
import com.example.FoodSave.foodlisting.service.FoodListingService;
import com.example.FoodSave.ml.sellthrough.SellThroughService;
import com.example.FoodSave.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** "Picked for you": the collaborative recommender applied to the customer's city catalogue. */
@Service
@RequiredArgsConstructor
public class PersonalRecommendationService {
    static final int MAX_LIMIT = 12;

    private final FoodListingService foodListingService;
    private final FoodListingRepository listingRepository;
    private final OrderRepository orderRepository;

    public record Item(FoodListingResponse listing, double score, CollaborativeRecommender.Reason reason,
                       String reasonDetail) { }

    public record Response(boolean personalized, List<Item> items) { }

    @Transactional(readOnly = true)
    public Response recommend(String city, int limit) {
        UUID userId = CurrentUser.get().getId();
        List<FoodListingResponse> available = foodListingService.getActiveListings(city);
        if (available.isEmpty()) return new Response(false, List.of());

        Map<UUID, FoodListingResponse> byId = available.stream().collect(Collectors.toMap(
                FoodListingResponse::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        Map<UUID, UUID> businessOf = listingRepository.findAllById(byId.keySet()).stream()
                .collect(Collectors.toMap(FoodListing::getId, listing -> listing.getBusiness().getId()));

        List<CollaborativeRecommender.Candidate> candidates = new ArrayList<>();
        for (FoodListingResponse listing : available) {
            UUID businessId = businessOf.get(listing.getId());
            if (businessId == null) continue;
            double base = listing.getRecommendationScore() == null ? 0 : listing.getRecommendationScore();
            candidates.add(new CollaborativeRecommender.Candidate(listing.getId(), businessId, listing.getCategory(), base));
        }
        List<CollaborativeRecommender.Interaction> interactions =
                orderRepository.interactions(SellThroughService.DEMAND_STATUSES).stream()
                        .map(row -> new CollaborativeRecommender.Interaction(
                                (UUID) row[0], (UUID) row[1], (String) row[2], (FoodCategory) row[3]))
                        .toList();

        CollaborativeRecommender.Result result = CollaborativeRecommender.rank(userId, interactions, candidates,
                Math.max(1, Math.min(limit, MAX_LIMIT)));
        List<Item> items = result.items().stream()
                .map(s -> new Item(byId.get(s.listingId()), s.score(), s.reason(), s.detail()))
                .toList();
        return new Response(result.personalized(), items);
    }
}
