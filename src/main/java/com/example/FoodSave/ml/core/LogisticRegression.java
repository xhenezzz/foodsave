package com.example.FoodSave.ml.core;

import java.util.Arrays;

/**
 * Binary logistic regression trained with full-batch gradient descent and L2 regularisation.
 * Features are standardised (z-score) with statistics from the training set, so weights are
 * comparable with each other and can be used to explain a prediction. Immutable and thread-safe.
 * Plain Java on purpose: the data sets here are small and an external ML runtime is not needed.
 */
public final class LogisticRegression {
    private final double[] mean;
    private final double[] scale;
    private final double[] weights;
    private final double bias;

    private LogisticRegression(double[] mean, double[] scale, double[] weights, double bias) {
        this.mean = mean;
        this.scale = scale;
        this.weights = weights;
        this.bias = bias;
    }

    /**
     * A model with hand-set weights on raw (unscaled) features, used as a cold-start prior.
     * {@code reference} is a typical example and {@code bias} is its logit, so contributions
     * explain how an example differs from that typical one.
     */
    public static LogisticRegression ofWeights(double[] weights, double[] reference, double bias) {
        if (weights.length != reference.length) throw new IllegalArgumentException("Sizes differ");
        double[] ones = new double[weights.length];
        Arrays.fill(ones, 1.0);
        return new LogisticRegression(reference.clone(), ones, weights.clone(), bias);
    }

    public static LogisticRegression fit(double[][] x, int[] y, Options options) {
        if (x.length == 0 || x.length != y.length) {
            throw new IllegalArgumentException("Training set is empty or labels do not match rows");
        }
        int n = x.length;
        int d = x[0].length;
        double[] mean = new double[d];
        double[] scale = new double[d];
        for (double[] row : x) {
            if (row.length != d) throw new IllegalArgumentException("Rows have different lengths");
            for (int j = 0; j < d; j++) mean[j] += row[j] / n;
        }
        for (double[] row : x) {
            for (int j = 0; j < d; j++) scale[j] += (row[j] - mean[j]) * (row[j] - mean[j]) / n;
        }
        for (int j = 0; j < d; j++) {
            scale[j] = Math.sqrt(scale[j]);
            if (scale[j] < 1e-9) scale[j] = 1.0; // constant column: leave it centred, weight stays ~0
        }
        double[][] z = new double[n][d];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < d; j++) z[i][j] = (x[i][j] - mean[j]) / scale[j];
        }

        double[] w = new double[d];
        double b = 0;
        double[] gradient = new double[d];
        for (int epoch = 0; epoch < options.epochs(); epoch++) {
            Arrays.fill(gradient, 0);
            double gradientBias = 0;
            for (int i = 0; i < n; i++) {
                double error = sigmoid(dot(w, z[i]) + b) - y[i];
                for (int j = 0; j < d; j++) gradient[j] += error * z[i][j];
                gradientBias += error;
            }
            for (int j = 0; j < d; j++) {
                w[j] -= options.learningRate() * (gradient[j] / n + options.l2() * w[j]);
            }
            b -= options.learningRate() * gradientBias / n;
        }
        return new LogisticRegression(mean, scale, w, b);
    }

    public double predict(double[] features) {
        return sigmoid(logit(features));
    }

    public double logit(double[] features) {
        if (features.length != weights.length) {
            throw new IllegalArgumentException("Expected " + weights.length + " features, got " + features.length);
        }
        double sum = bias;
        for (int j = 0; j < weights.length; j++) sum += weights[j] * (features[j] - mean[j]) / scale[j];
        return sum;
    }

    /** Contribution of each feature to the logit, relative to an average example. */
    public double[] contributions(double[] features) {
        double[] result = new double[weights.length];
        for (int j = 0; j < weights.length; j++) result[j] = weights[j] * (features[j] - mean[j]) / scale[j];
        return result;
    }

    /** Weights in standardised units: the effect of a one-standard-deviation change. */
    public double[] weights() {
        return weights.clone();
    }

    static double sigmoid(double value) {
        if (value >= 0) return 1.0 / (1.0 + Math.exp(-value));
        double e = Math.exp(value);
        return e / (1.0 + e);
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0;
        for (int j = 0; j < a.length; j++) sum += a[j] * b[j];
        return sum;
    }

    public record Options(int epochs, double learningRate, double l2) {
        public static Options defaults() {
            return new Options(600, 0.3, 0.02);
        }
    }
}
