package com.example.FoodSave.ml;

import com.example.FoodSave.foodlisting.entity.FoodCategory;
import com.example.FoodSave.ml.sellthrough.SellThroughModel;
import com.example.FoodSave.ml.sellthrough.SellThroughModel.ClosedOffer;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SellThroughModelTest {
    private static final LocalDateTime EVENING = LocalDateTime.of(2026, 11, 18, 18, 0);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

    private static SellThroughModel.Forecast forecast(SellThroughModel model, UUID business, double price, int qty) {
        return model.forecast(business, FoodCategory.BAKERY, 2000, price, qty, EVENING, EVENING.plusHours(3));
    }

    @Test
    void coldStartUsesThePriorAndRewardsDiscounts() {
        SellThroughModel model = SellThroughModel.untrained();
        var small = forecast(model, null, 1800, 5); // 10% off
        var big = forecast(model, null, 600, 5);    // 70% off
        assertEquals("PRIOR", small.source());
        assertEquals(0, small.trainingSamples());
        assertTrue(big.probability() > small.probability() + 0.3);
        assertTrue(forecast(model, null, 1000, 2).probability() > forecast(model, null, 1000, 40).probability(),
                "big batches are harder to sell out");
        assertEquals(10, small.currentDiscountPercent());
        assertEquals(70, big.currentDiscountPercent());
    }

    @Test
    void recommendsTheSmallestDiscountThatReachesTheTarget() {
        var f = forecast(SellThroughModel.untrained(), null, 1800, 5);
        var target = f.curve().stream().filter(p -> p.probability() >= 0.8).findFirst().orElseThrow();
        assertEquals(target.discountPercent(), f.recommendedDiscountPercent());
        assertEquals(target.probability(), f.recommendedProbability());
        assertEquals(Math.round(2000 * (100 - target.discountPercent()) / 100.0), f.recommendedPrice());
        assertEquals(17, f.curve().size(), "10%..90% in 5% steps");
        for (int i = 1; i < f.curve().size(); i++) {
            assertTrue(f.curve().get(i).probability() >= f.curve().get(i - 1).probability(), "monotonic in discount");
        }
        assertFalse(f.factors().isEmpty());
        assertTrue(f.factors().size() <= 3);
        assertEquals("Размер скидки", f.factors().get(0).label(), "a 10% discount is the main drag");
        assertTrue(f.factors().get(0).impact() < 0);
    }

    @Test
    void tooLittleHistoryKeepsThePrior() {
        List<ClosedOffer> offers = synthetic(20, new Random(1), UUID.randomUUID(), UUID.randomUUID());
        SellThroughModel model = SellThroughModel.train(offers, NOW);
        assertEquals("PRIOR", model.status().source());
        assertEquals(20, model.status().samples());
        assertNull(model.status().cvAuc());
        assertEquals(0.0, model.status().learnedWeight());
    }

    @Test
    void learnsFromHistoryAndReportsCrossValidatedQuality() {
        UUID reliable = UUID.randomUUID();
        UUID struggling = UUID.randomUUID();
        SellThroughModel model = SellThroughModel.train(synthetic(300, new Random(3), reliable, struggling), NOW);
        var status = model.status();
        assertEquals("TRAINED", status.source());
        assertEquals(300, status.samples());
        assertNotNull(status.cvAuc());
        assertTrue(status.cvAuc() > 0.75, "cv AUC " + status.cvAuc());
        assertTrue(status.learnedWeight() > 0.85 && status.learnedWeight() < 1);
        assertEquals(NOW, status.trainedAt());
        assertEquals("Размер скидки", status.weights().get(0).label(), "discount drives the synthetic data");

        var forReliable = forecast(model, reliable, 1000, 5);
        var forStruggling = forecast(model, struggling, 1000, 5);
        assertEquals("TRAINED", forReliable.source());
        assertTrue(forReliable.probability() > forStruggling.probability(), "track record is learned");
        assertTrue(forecast(model, reliable, 400, 5).probability() > forecast(model, reliable, 1600, 5).probability());
    }

    @Test
    void oneSidedHistoryDoesNotTrain() {
        List<ClosedOffer> history = new ArrayList<>();
        UUID business = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        for (int i = 0; i < 50; i++) {
            history.add(new ClosedOffer(business, FoodCategory.BAKERY, 2000, 800, 3, EVENING, EVENING.plusHours(2), true));
        }
        for (int i = 0; i < 4; i++) {
            history.add(new ClosedOffer(other, FoodCategory.BAKERY, 2000, 1800, 3, EVENING, EVENING.plusHours(2), false));
        }
        SellThroughModel model = SellThroughModel.train(history, NOW);
        assertEquals("PRIOR", model.status().source(), "fewer than 5 unsold offers");
        assertEquals(0.926, model.status().positiveRate());
        // The business's perfect record still lifts its forecast above an unknown business.
        assertTrue(forecast(model, business, 1000, 5).probability() > forecast(model, UUID.randomUUID(), 1000, 5).probability());
    }

    /** Offers that sell out mostly because of discount, small batches and a good business. */
    private static List<ClosedOffer> synthetic(int n, Random random, UUID reliable, UUID struggling) {
        FoodCategory[] categories = FoodCategory.values();
        List<ClosedOffer> offers = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            boolean good = random.nextBoolean();
            double discount = 0.1 + random.nextDouble() * 0.8;
            int quantity = 1 + random.nextInt(20);
            double original = 800 + random.nextInt(3200);
            double logit = 7 * (discount - 0.5) - 0.12 * (quantity - 10) + (good ? 1.2 : -1.2) + random.nextGaussian() * 0.6;
            LocalDateTime start = EVENING.minusDays(random.nextInt(60)).withHour(8 + random.nextInt(12));
            offers.add(new ClosedOffer(good ? reliable : struggling, categories[random.nextInt(categories.length)],
                    original, Math.round(original * (1 - discount)), quantity, start, start.plusHours(1 + random.nextInt(4)),
                    logit > 0));
        }
        return offers;
    }
}
