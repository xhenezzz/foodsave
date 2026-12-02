package com.example.FoodSave.ml.sellthrough;

import com.example.FoodSave.foodlisting.entity.FoodCategory;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Draft offer parameters the business is about to publish. */
public record SellThroughRequest(
        FoodCategory category,
        @NotNull @Positive BigDecimal originalPrice,
        @NotNull @Positive BigDecimal foodSavePrice,
        @NotNull @Min(1) @Max(1000) Integer quantity,
        @NotNull LocalDateTime pickupStart,
        @NotNull LocalDateTime pickupEnd) {
}
