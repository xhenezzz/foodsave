package com.example.FoodSave.ml;

import com.example.FoodSave.foodlisting.entity.FoodCategory;
import com.example.FoodSave.ml.recommend.CollaborativeRecommender;
import com.example.FoodSave.ml.recommend.CollaborativeRecommender.Candidate;
import com.example.FoodSave.ml.recommend.CollaborativeRecommender.Interaction;
import com.example.FoodSave.ml.recommend.CollaborativeRecommender.Reason;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CollaborativeRecommenderTest {
    private final UUID me = UUID.randomUUID();
    private final UUID anna = UUID.randomUUID();
    private final UUID boris = UUID.randomUUID();
    private final UUID bakery = UUID.randomUUID();
    private final UUID cafe = UUID.randomUUID();
    private final UUID shop = UUID.randomUUID();

    private Interaction order(UUID user, UUID business, FoodCategory category) {
        String name = business.equals(bakery) ? "Пекарня" : business.equals(cafe) ? "Кафе" : "Магазин";
        return new Interaction(user, business, name, category);
    }

    @Test
    void noSignalMeansNoRow() {
        var candidates = List.of(new Candidate(UUID.randomUUID(), bakery, FoodCategory.BAKERY, 50));
        var result = CollaborativeRecommender.rank(me, List.of(), candidates, 6);
        assertFalse(result.personalized());
        assertTrue(result.items().isEmpty());
        assertTrue(CollaborativeRecommender.rank(me, List.of(order(anna, cafe, FoodCategory.READY_MEALS)), List.of(), 6)
                .items().isEmpty());
    }

    @Test
    void newCustomerGetsPopularPlaces() {
        UUID popular = UUID.randomUUID();
        UUID quiet = UUID.randomUUID();
        var interactions = List.of(order(anna, cafe, FoodCategory.READY_MEALS), order(boris, cafe, FoodCategory.READY_MEALS));
        var result = CollaborativeRecommender.rank(me, interactions,
                List.of(new Candidate(quiet, shop, FoodCategory.GROCERIES, 60), new Candidate(popular, cafe, FoodCategory.READY_MEALS, 40)), 6);
        assertFalse(result.personalized());
        assertEquals(popular, result.items().get(0).listingId());
        assertEquals(Reason.POPULAR, result.items().get(0).reason());
        assertEquals("Кафе", result.items().get(0).detail());
        assertEquals(Reason.BEST_VALUE, result.items().get(1).reason());
    }

    @Test
    void favouriteCategoryWinsOverASlightlyBetterDeal() {
        UUID croissant = UUID.randomUUID();
        UUID milk = UUID.randomUUID();
        List<Interaction> interactions = new ArrayList<>();
        for (int i = 0; i < 4; i++) interactions.add(order(me, shop, FoodCategory.BAKERY));
        interactions.add(order(anna, shop, FoodCategory.DAIRY));
        var result = CollaborativeRecommender.rank(me, interactions, List.of(
                new Candidate(milk, cafe, FoodCategory.DAIRY, 70),
                new Candidate(croissant, bakery, FoodCategory.BAKERY, 55)), 6);
        assertTrue(result.personalized());
        assertEquals(croissant, result.items().get(0).listingId());
        assertEquals(Reason.CATEGORY, result.items().get(0).reason());
        assertEquals("BAKERY", result.items().get(0).detail());
    }

    @Test
    void collaborativeFilteringSuggestsWhereSimilarCustomersGo() {
        // Anna and Boris order from both the bakery and the cafe; I only know the bakery.
        var interactions = List.of(
                order(anna, bakery, FoodCategory.BAKERY), order(anna, cafe, FoodCategory.READY_MEALS),
                order(boris, bakery, FoodCategory.BAKERY), order(boris, cafe, FoodCategory.READY_MEALS),
                order(boris, shop, FoodCategory.GROCERIES),
                order(me, bakery, FoodCategory.BAKERY));
        UUID lunch = UUID.randomUUID();
        UUID pasta = UUID.randomUUID();
        var result = CollaborativeRecommender.rank(me, interactions, List.of(
                new Candidate(pasta, shop, FoodCategory.GROCERIES, 50),
                new Candidate(lunch, cafe, FoodCategory.READY_MEALS, 50)), 6);
        var first = result.items().get(0);
        assertEquals(lunch, first.listingId());
        assertEquals(Reason.SIMILAR, first.reason());
        assertEquals("Пекарня", first.detail());
        assertTrue(first.score() > result.items().get(1).score());
    }

    @Test
    void regularPlacesAreMarkedAsRepeat() {
        UUID bread = UUID.randomUUID();
        var interactions = List.of(order(me, bakery, FoodCategory.BAKERY), order(me, bakery, FoodCategory.BAKERY),
                order(me, cafe, FoodCategory.READY_MEALS));
        var result = CollaborativeRecommender.rank(me, interactions,
                List.of(new Candidate(bread, bakery, FoodCategory.DESSERTS, 30)), 6);
        assertEquals(Reason.REPEAT, result.items().get(0).reason());
        assertEquals("Пекарня", result.items().get(0).detail());
    }

    @Test
    void limitAndScoreRange() {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 20; i++) candidates.add(new Candidate(UUID.randomUUID(), shop, FoodCategory.OTHER, i * 5));
        var result = CollaborativeRecommender.rank(me, List.of(order(me, shop, FoodCategory.OTHER)), candidates, 4);
        assertEquals(4, result.items().size());
        for (var item : result.items()) assertTrue(item.score() >= 0 && item.score() <= 100);
        assertTrue(result.items().get(0).score() >= result.items().get(3).score());
    }
}
