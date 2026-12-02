package com.example.FoodSave.ml.sellthrough;

import com.example.FoodSave.foodlisting.entity.FoodCategory;
import com.example.FoodSave.ml.core.LogisticRegression;
import com.example.FoodSave.ml.core.Metrics;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Sell-through model: probability that an offer sells out before the pickup window ends.
 * Learns from closed offers; until there is enough history it falls back to a hand-tuned prior,
 * and with little history the learned and prior predictions are blended (shrinkage).
 * Pure logic without Spring, so it is fully unit-tested.
 */
public final class SellThroughModel {
    static final int MIN_SAMPLES = 30;
    static final int MIN_PER_CLASS = 5;
    /** Weight of the learned model is n / (n + SHRINKAGE). */
    static final double SHRINKAGE = 40;
    /** Business history smoothing: pseudo-offers at the platform-wide rate. */
    static final double TRACK_RECORD_PRIOR = 3;
    static final double TARGET_PROBABILITY = 0.8;
    static final int MIN_DISCOUNT = 10;
    static final int MAX_DISCOUNT = 90;
    private static final int FOLDS = 5;
    private static final LogisticRegression.Options OPTIONS = LogisticRegression.Options.defaults();

    private final LogisticRegression prior;
    private final LogisticRegression trained;
    private final int samples;
    private final double positiveRate;
    private final Double cvAuc;
    private final Double cvAccuracy;
    private final LocalDateTime trainedAt;
    private final Map<UUID, int[]> businessHistory;

    private SellThroughModel(LogisticRegression trained, int samples, double positiveRate, Double cvAuc,
                             Double cvAccuracy, LocalDateTime trainedAt, Map<UUID, int[]> businessHistory) {
        this.prior = priorModel();
        this.trained = trained;
        this.samples = samples;
        this.positiveRate = positiveRate;
        this.cvAuc = cvAuc;
        this.cvAccuracy = cvAccuracy;
        this.trainedAt = trainedAt;
        this.businessHistory = businessHistory;
    }

    /** A closed offer: how it was published and whether all units were taken. */
    public record ClosedOffer(UUID businessId, FoodCategory category, double originalPrice, double foodSavePrice,
                              int initialQuantity, LocalDateTime pickupStart, LocalDateTime pickupEnd,
                              boolean soldOut) { }

    public record Status(String source, int samples, double positiveRate, Double cvAuc, Double cvAccuracy,
                         LocalDateTime trainedAt, double learnedWeight, List<Factor> weights) { }

    public record Factor(String label, double impact) { }

    public record CurvePoint(int discountPercent, double probability) { }

    public record Forecast(double probability, int currentDiscountPercent, int recommendedDiscountPercent,
                           double recommendedPrice, double recommendedProbability, List<CurvePoint> curve,
                           List<Factor> factors, String source, int trainingSamples) { }

    public static SellThroughModel untrained() {
        return new SellThroughModel(null, 0, 0, null, null, null, Map.of());
    }

    public static SellThroughModel train(List<ClosedOffer> offers, LocalDateTime now) {
        Map<UUID, int[]> history = new HashMap<>(); // businessId -> {soldOut, total}
        int positives = 0;
        for (ClosedOffer offer : offers) {
            int[] counts = history.computeIfAbsent(offer.businessId(), id -> new int[2]);
            if (offer.soldOut()) {
                counts[0]++;
                positives++;
            }
            counts[1]++;
        }
        int n = offers.size();
        double rate = n == 0 ? 0 : (double) positives / n;
        if (n < MIN_SAMPLES || positives < MIN_PER_CLASS || n - positives < MIN_PER_CLASS) {
            return new SellThroughModel(null, n, rate, null, null, now, history);
        }

        double globalRate = rate;
        double[][] x = new double[n][];
        int[] y = new int[n];
        for (int i = 0; i < n; i++) {
            ClosedOffer offer = offers.get(i);
            int[] counts = history.get(offer.businessId());
            // Leave-one-out: an offer's own outcome must not leak into its track-record feature.
            int sold = counts[0] - (offer.soldOut() ? 1 : 0);
            int total = counts[1] - 1;
            x[i] = features(offer, smoothedRate(sold, total, globalRate));
            y[i] = offer.soldOut() ? 1 : 0;
        }
        double[] oof = Metrics.crossValidatedScores(x, y, FOLDS, 42, OPTIONS);
        LogisticRegression model = LogisticRegression.fit(x, y, OPTIONS);
        return new SellThroughModel(model, n, rate, round((Double) Metrics.auc(oof, y)), round((Double) Metrics.accuracy(oof, y)),
                now, history);
    }

    public Forecast forecast(UUID businessId, FoodCategory category, double originalPrice, double foodSavePrice,
                             int quantity, LocalDateTime pickupStart, LocalDateTime pickupEnd) {
        double track = trackRecord(businessId);
        double[] base = SellThroughFeatures.vector(category, originalPrice, foodSavePrice, quantity,
                pickupStart, pickupEnd, track);
        double probability = probability(base);

        List<CurvePoint> curve = new ArrayList<>();
        CurvePoint best = null;
        CurvePoint firstAboveTarget = null;
        for (int percent = MIN_DISCOUNT; percent <= MAX_DISCOUNT; percent += 5) {
            double p = probability(SellThroughFeatures.withDiscount(base, originalPrice, percent / 100.0));
            CurvePoint point = new CurvePoint(percent, round(p));
            curve.add(point);
            if (best == null || p > best.probability()) best = point;
            if (firstAboveTarget == null && p >= TARGET_PROBABILITY) firstAboveTarget = point;
        }
        // The smallest discount that reaches the target keeps the seller's margin.
        CurvePoint recommended = firstAboveTarget != null ? firstAboveTarget : best;
        int current = (int) Math.round(base[SellThroughFeatures.DISCOUNT] * 100);
        return new Forecast(round(probability), current, recommended.discountPercent(),
                Math.round(originalPrice * (100 - recommended.discountPercent()) / 100.0),
                recommended.probability(), curve, explain(base), source(), samples);
    }

    public Status status() {
        double[] weights = (trained != null ? trained : prior).weights();
        Map<String, Double> grouped = new LinkedHashMap<>();
        for (int j = 0; j < weights.length; j++) {
            grouped.merge(SellThroughFeatures.LABELS[j], Math.abs(weights[j]), Double::sum);
        }
        List<Factor> factors = grouped.entrySet().stream()
                .map(e -> new Factor(e.getKey(), round(e.getValue())))
                .sorted(Comparator.comparingDouble((Factor f) -> f.impact()).reversed())
                .toList();
        return new Status(source(), samples, round(positiveRate), cvAuc, cvAccuracy, trainedAt,
                round(learnedWeight()), factors);
    }

    double probability(double[] features) {
        double p = prior.predict(features);
        if (trained == null) return p;
        double w = learnedWeight();
        return w * trained.predict(features) + (1 - w) * p;
    }

    double trackRecord(UUID businessId) {
        int[] counts = businessId == null ? null : businessHistory.get(businessId);
        double global = samples > 0 ? positiveRate : 0.5;
        return counts == null ? global : smoothedRate(counts[0], counts[1], global);
    }

    private List<Factor> explain(double[] features) {
        double[] prior = this.prior.contributions(features);
        double[] learned = trained == null ? null : trained.contributions(features);
        double w = learnedWeight();
        Map<String, Double> grouped = new LinkedHashMap<>();
        for (int j = 0; j < features.length; j++) {
            double c = learned == null ? prior[j] : w * learned[j] + (1 - w) * prior[j];
            grouped.merge(SellThroughFeatures.LABELS[j], c, Double::sum);
        }
        return grouped.entrySet().stream()
                .filter(e -> Math.abs(e.getValue()) >= 0.1)
                .map(e -> new Factor(e.getKey(), round(e.getValue())))
                .sorted(Comparator.comparingDouble((Factor f) -> Math.abs(f.impact())).reversed())
                .limit(3)
                .toList();
    }

    private double learnedWeight() {
        return trained == null ? 0 : samples / (samples + SHRINKAGE);
    }

    private String source() {
        return trained == null ? "PRIOR" : "TRAINED";
    }

    private static double[] features(ClosedOffer offer, double trackRecord) {
        return SellThroughFeatures.vector(offer.category(), offer.originalPrice(), offer.foodSavePrice(),
                offer.initialQuantity(), offer.pickupStart(), offer.pickupEnd(), trackRecord);
    }

    static double smoothedRate(int sold, int total, double globalRate) {
        return (sold + TRACK_RECORD_PRIOR * globalRate) / (total + TRACK_RECORD_PRIOR);
    }

    /**
     * Cold-start prior from domain knowledge: bigger discounts and good track records sell out,
     * large batches and pricey items less so, ready meals and bakery go fastest.
     * The reference is a typical offer (50% off, 1 500 ₸, 5 portions, 18:00–21:00 on a weekday).
     */
    static LogisticRegression priorModel() {
        LocalDateTime start = LocalDate.of(2026, 1, 7).atTime(18, 0); // a Wednesday
        double[] reference = SellThroughFeatures.vector(FoodCategory.OTHER, 3000, 1500, 5, start,
                start.plusHours(3), 0.5);
        double[] weights = {
                5.0,   // discount
                -0.6,  // price
                -0.5,  // quantity
                0.08,  // pickup window, hours
                0, 0,  // time of day
                0.2,   // weekend
                2.0,   // business track record
                0.35, 0.3, 0.15, 0, -0.1, -0.2, -0.3, -0.1 // categories vs OTHER
        };
        return LogisticRegression.ofWeights(weights, reference, 0.2);
    }

    private static double round(double value) {
        return Double.isNaN(value) ? value : Math.round(value * 1000) / 1000.0;
    }

    private static Double round(Double value) {
        return value == null || value.isNaN() ? null : round(value.doubleValue());
    }
}
