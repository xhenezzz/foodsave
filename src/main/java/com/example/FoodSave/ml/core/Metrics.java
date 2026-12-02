package com.example.FoodSave.ml.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Evaluation helpers: ROC AUC, accuracy and k-fold cross-validation. */
public final class Metrics {
    private Metrics() { }

    /** Probability that a random positive is scored above a random negative (ties count half). */
    public static double auc(double[] scores, int[] labels) {
        long positives = 0;
        long negatives = 0;
        double wins = 0;
        for (int i = 0; i < scores.length; i++) {
            if (labels[i] != 1) continue;
            positives++;
            for (int j = 0; j < scores.length; j++) {
                if (labels[j] == 1) continue;
                if (scores[i] > scores[j]) wins += 1;
                else if (scores[i] == scores[j]) wins += 0.5;
            }
        }
        for (int label : labels) if (label != 1) negatives++;
        if (positives == 0 || negatives == 0) return Double.NaN;
        return wins / (positives * negatives);
    }

    public static double accuracy(double[] scores, int[] labels) {
        if (scores.length == 0) return Double.NaN;
        int correct = 0;
        for (int i = 0; i < scores.length; i++) if ((scores[i] >= 0.5 ? 1 : 0) == labels[i]) correct++;
        return (double) correct / scores.length;
    }

    /** Out-of-fold predictions: every example is scored by a model that never saw it. */
    public static double[] crossValidatedScores(double[][] x, int[] y, int folds, long seed,
                                                LogisticRegression.Options options) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < x.length; i++) order.add(i);
        Collections.shuffle(order, new Random(seed));
        double[] scores = new double[x.length];
        for (int fold = 0; fold < folds; fold++) {
            List<Integer> train = new ArrayList<>();
            List<Integer> test = new ArrayList<>();
            for (int k = 0; k < order.size(); k++) (k % folds == fold ? test : train).add(order.get(k));
            if (test.isEmpty() || train.isEmpty()) continue;
            double[][] trainX = new double[train.size()][];
            int[] trainY = new int[train.size()];
            for (int k = 0; k < train.size(); k++) {
                trainX[k] = x[train.get(k)];
                trainY[k] = y[train.get(k)];
            }
            LogisticRegression model = LogisticRegression.fit(trainX, trainY, options);
            for (int index : test) scores[index] = model.predict(x[index]);
        }
        return scores;
    }
}
