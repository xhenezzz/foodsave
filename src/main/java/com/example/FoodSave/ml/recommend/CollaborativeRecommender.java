package com.example.FoodSave.ml.recommend;

import com.example.FoodSave.foodlisting.entity.FoodCategory;

import java.util.*;

/**
 * Personal ranking of the catalogue from order history.
 * <ul>
 *   <li>Category affinity: the customer's category distribution, smoothed towards the platform's
 *       (a Dirichlet prior), so a single order does not dominate.</li>
 *   <li>Item-based collaborative filtering: two places are similar when the same customers order
 *       from both (cosine similarity over customer sets); unseen places similar to the customer's
 *       favourites score higher.</li>
 *   <li>Repeat signal: places the customer already returns to.</li>
 * </ul>
 * The personal part is blended with the existing value score (discount, rating, stock, distance).
 * Customers without history get platform popularity instead. Pure logic, no Spring.
 */
public final class CollaborativeRecommender {
    static final double CATEGORY_PRIOR = 2.0;
    static final double PERSONAL_WEIGHT = 0.6;
    static final double CATEGORY_WEIGHT = 0.45;
    static final double SIMILARITY_WEIGHT = 0.35;
    static final double REPEAT_WEIGHT = 0.20;

    private CollaborativeRecommender() { }

    public enum Reason { CATEGORY, SIMILAR, REPEAT, POPULAR, BEST_VALUE }

    public record Interaction(UUID userId, UUID businessId, String businessName, FoodCategory category) { }

    /** A listing available right now; baseScore is the 0..100 value score. */
    public record Candidate(UUID listingId, UUID businessId, FoodCategory category, double baseScore) { }

    public record Scored(UUID listingId, double score, Reason reason, String detail) { }

    public record Result(boolean personalized, List<Scored> items) { }

    public static Result rank(UUID userId, List<Interaction> interactions, List<Candidate> candidates, int limit) {
        if (candidates.isEmpty() || interactions.isEmpty()) return new Result(false, List.of());

        Map<UUID, String> names = new HashMap<>();
        Map<UUID, Set<UUID>> customersByBusiness = new HashMap<>();
        Map<UUID, Integer> ordersByBusiness = new HashMap<>();
        Map<FoodCategory, Integer> globalCategories = new EnumMap<>(FoodCategory.class);
        Map<FoodCategory, Integer> userCategories = new EnumMap<>(FoodCategory.class);
        Map<UUID, Integer> userBusinesses = new HashMap<>();
        int userTotal = 0;
        for (Interaction i : interactions) {
            FoodCategory category = i.category() == null ? FoodCategory.OTHER : i.category();
            names.putIfAbsent(i.businessId(), i.businessName());
            customersByBusiness.computeIfAbsent(i.businessId(), id -> new HashSet<>()).add(i.userId());
            ordersByBusiness.merge(i.businessId(), 1, Integer::sum);
            globalCategories.merge(category, 1, Integer::sum);
            if (i.userId().equals(userId)) {
                userCategories.merge(category, 1, Integer::sum);
                userBusinesses.merge(i.businessId(), 1, Integer::sum);
                userTotal++;
            }
        }

        List<Scored> scored = new ArrayList<>();
        if (userTotal == 0) {
            int maxOrders = Collections.max(ordersByBusiness.values());
            for (Candidate c : candidates) {
                double popularity = ordersByBusiness.getOrDefault(c.businessId(), 0) / (double) maxOrders;
                double score = 0.5 * c.baseScore() + 50 * popularity;
                scored.add(new Scored(c.listingId(), round(score),
                        popularity > 0 ? Reason.POPULAR : Reason.BEST_VALUE,
                        popularity > 0 ? names.get(c.businessId()) : null));
            }
            return new Result(false, top(scored, limit));
        }

        int categories = FoodCategory.values().length;
        int total = interactions.size();
        Map<FoodCategory, Double> affinity = new EnumMap<>(FoodCategory.class);
        double maxAffinity = 0;
        for (FoodCategory category : FoodCategory.values()) {
            double global = (globalCategories.getOrDefault(category, 0) + 1.0) / (total + categories);
            double a = (userCategories.getOrDefault(category, 0) + CATEGORY_PRIOR * global) / (userTotal + CATEGORY_PRIOR);
            affinity.put(category, a);
            maxAffinity = Math.max(maxAffinity, a);
        }

        for (Candidate c : candidates) {
            FoodCategory category = c.category() == null ? FoodCategory.OTHER : c.category();
            double categoryScore = affinity.get(category) / maxAffinity;
            double repeat = userBusinesses.getOrDefault(c.businessId(), 0) / (double) userTotal;

            double similarity = 0;
            double bestSimilarity = 0;
            UUID mostSimilar = null;
            if (!userBusinesses.containsKey(c.businessId())) {
                for (Map.Entry<UUID, Integer> favourite : userBusinesses.entrySet()) {
                    double s = cosine(customersByBusiness.get(c.businessId()), customersByBusiness.get(favourite.getKey()));
                    similarity += favourite.getValue() * s;
                    if (s > bestSimilarity) {
                        bestSimilarity = s;
                        mostSimilar = favourite.getKey();
                    }
                }
                similarity /= userTotal;
            }

            double fromCategory = CATEGORY_WEIGHT * categoryScore;
            double fromSimilarity = SIMILARITY_WEIGHT * similarity;
            double fromRepeat = REPEAT_WEIGHT * repeat;
            double personal = fromCategory + fromSimilarity + fromRepeat;
            double score = 100 * PERSONAL_WEIGHT * personal + (1 - PERSONAL_WEIGHT) * c.baseScore();

            Reason reason;
            String detail = null;
            if (repeat >= 0.25) {
                reason = Reason.REPEAT;
                detail = names.get(c.businessId());
            } else if (mostSimilar != null && fromSimilarity >= 0.05) {
                reason = Reason.SIMILAR;
                detail = names.get(mostSimilar);
            } else if (userCategories.containsKey(category) && categoryScore >= 0.6) {
                reason = Reason.CATEGORY;
                detail = category.name();
            } else {
                reason = Reason.BEST_VALUE;
            }
            scored.add(new Scored(c.listingId(), round(score), reason, detail));
        }
        return new Result(true, top(scored, limit));
    }

    static double cosine(Set<UUID> a, Set<UUID> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0;
        Set<UUID> smaller = a.size() <= b.size() ? a : b;
        Set<UUID> larger = smaller == a ? b : a;
        int common = 0;
        for (UUID id : smaller) if (larger.contains(id)) common++;
        return common / Math.sqrt((double) a.size() * b.size());
    }

    private static List<Scored> top(List<Scored> scored, int limit) {
        return scored.stream()
                .sorted(Comparator.comparingDouble(Scored::score).reversed()
                        .thenComparing(s -> s.listingId().toString()))
                .limit(Math.max(0, limit))
                .toList();
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
