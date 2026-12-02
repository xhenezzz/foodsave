package com.example.FoodSave.ml.sellthrough;

import com.example.FoodSave.foodlisting.entity.FoodCategory;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Turns an offer into the numeric feature vector used by the sell-through model.
 * The same code builds training rows from closed listings and the row for a forecast,
 * so training and serving can never drift apart.
 */
public final class SellThroughFeatures {
    /** Feature names in vector order. Labels are shown in explanations; equal labels are summed. */
    public static final String[] NAMES = {
            "discount", "price", "quantity", "pickupWindow", "hourSin", "hourCos", "weekend",
            "businessTrackRecord", "readyMeals", "bakery", "desserts", "dairy", "produce",
            "meatFish", "groceries", "drinks"
    };
    public static final String[] LABELS = {
            "Размер скидки", "Цена после скидки", "Количество порций", "Длина окна выдачи",
            "Время выдачи", "Время выдачи", "День недели", "История продаж заведения",
            "Категория товара", "Категория товара", "Категория товара", "Категория товара",
            "Категория товара", "Категория товара", "Категория товара", "Категория товара"
    };
    private static final FoodCategory[] ONE_HOT = {
            FoodCategory.READY_MEALS, FoodCategory.BAKERY, FoodCategory.DESSERTS, FoodCategory.DAIRY,
            FoodCategory.FRUITS_VEGETABLES, FoodCategory.MEAT_FISH, FoodCategory.GROCERIES, FoodCategory.DRINKS
    };
    static final int DISCOUNT = 0;
    static final int TRACK_RECORD = 7;

    private SellThroughFeatures() { }

    /**
     * @param businessSellOutRate smoothed share of the business's past offers that sold out (0..1)
     */
    public static double[] vector(FoodCategory category, double originalPrice, double foodSavePrice,
                                  int quantity, LocalDateTime pickupStart, LocalDateTime pickupEnd,
                                  double businessSellOutRate) {
        double discount = originalPrice > 0 ? clamp((originalPrice - foodSavePrice) / originalPrice, 0, 1) : 0;
        double hours = Duration.between(pickupStart, pickupEnd).toMinutes() / 60.0;
        double hour = pickupStart.getHour() + pickupStart.getMinute() / 60.0;
        DayOfWeek day = pickupStart.getDayOfWeek();

        double[] x = new double[NAMES.length];
        x[DISCOUNT] = discount;
        x[1] = Math.log1p(Math.max(0, foodSavePrice) / 1000.0); // tenge, compressed
        x[2] = Math.log1p(Math.max(0, quantity));
        x[3] = clamp(hours, 0, 24);
        x[4] = Math.sin(2 * Math.PI * hour / 24);
        x[5] = Math.cos(2 * Math.PI * hour / 24);
        x[6] = day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY ? 1 : 0;
        x[TRACK_RECORD] = clamp(businessSellOutRate, 0, 1);
        for (int k = 0; k < ONE_HOT.length; k++) x[8 + k] = ONE_HOT[k] == category ? 1 : 0;
        return x;
    }

    /** Same vector with another discount (and the matching price): used to sweep discounts. */
    static double[] withDiscount(double[] base, double originalPrice, double discount) {
        double[] x = base.clone();
        x[DISCOUNT] = discount;
        x[1] = Math.log1p(originalPrice * (1 - discount) / 1000.0);
        return x;
    }

    static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
