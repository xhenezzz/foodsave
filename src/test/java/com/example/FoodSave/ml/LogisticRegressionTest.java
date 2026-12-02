package com.example.FoodSave.ml;

import com.example.FoodSave.ml.core.LogisticRegression;
import com.example.FoodSave.ml.core.Metrics;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class LogisticRegressionTest {

    /** y = 1 when 3·a − 2·b + noise > 0; the second-to-last column is constant, the last is noise. */
    private static double[][] x;
    private static int[] y;

    static {
        Random random = new Random(7);
        x = new double[400][];
        y = new int[400];
        for (int i = 0; i < 400; i++) {
            double a = random.nextGaussian();
            double b = random.nextGaussian() * 10 + 50; // different scale on purpose
            x[i] = new double[]{a, b, 1.0, random.nextGaussian()};
            y[i] = 3 * a - 2 * (b - 50) / 10 + random.nextGaussian() * 0.5 > 0 ? 1 : 0;
        }
    }

    @Test
    void learnsTheSignalAndIgnoresNoise() {
        LogisticRegression model = LogisticRegression.fit(x, y, LogisticRegression.Options.defaults());
        double[] w = model.weights();
        assertTrue(w[0] > 1.0, "positive feature gets a positive weight");
        assertTrue(w[1] < -0.7, "negative feature gets a negative weight");
        assertEquals(0.0, w[2], 1e-9, "a constant column carries no information");
        assertTrue(Math.abs(w[3]) < Math.abs(w[0]) / 4, "noise gets a small weight");

        double[] scores = new double[x.length];
        for (int i = 0; i < x.length; i++) scores[i] = model.predict(x[i]);
        assertTrue(Metrics.auc(scores, y) > 0.95);
        assertTrue(Metrics.accuracy(scores, y) > 0.88);
    }

    @Test
    void crossValidationScoresOnlyUnseenRows() {
        double[] oof = Metrics.crossValidatedScores(x, y, 5, 42, LogisticRegression.Options.defaults());
        for (double score : oof) assertTrue(score > 0 && score < 1);
        assertTrue(Metrics.auc(oof, y) > 0.93, "generalises to held-out folds");
    }

    @Test
    void handSetPriorPredictsSigmoidOfBiasAtReference() {
        double[] reference = {0.5, 2.0};
        LogisticRegression prior = LogisticRegression.ofWeights(new double[]{4, -1}, reference, 0.0);
        assertEquals(0.5, prior.predict(reference), 1e-12);
        assertTrue(prior.predict(new double[]{0.8, 2.0}) > 0.7);
        assertArrayEquals(new double[]{1.2, -0.0}, prior.contributions(new double[]{0.8, 2.0}), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> prior.predict(new double[]{1}));
    }

    @Test
    void sigmoidIsNumericallyStable() {
        LogisticRegression model = LogisticRegression.ofWeights(new double[]{1}, new double[]{0}, 0);
        assertEquals(1.0, model.predict(new double[]{1000}), 1e-12);
        assertEquals(0.0, model.predict(new double[]{-1000}), 1e-12);
    }

    @Test
    void aucHandlesTiesAndSingleClass() {
        assertEquals(1.0, Metrics.auc(new double[]{0.9, 0.8, 0.2}, new int[]{1, 1, 0}));
        assertEquals(0.0, Metrics.auc(new double[]{0.1, 0.9}, new int[]{1, 0}));
        assertEquals(0.5, Metrics.auc(new double[]{0.5, 0.5}, new int[]{1, 0}));
        assertTrue(Double.isNaN(Metrics.auc(new double[]{0.5, 0.7}, new int[]{1, 1})));
    }
}
