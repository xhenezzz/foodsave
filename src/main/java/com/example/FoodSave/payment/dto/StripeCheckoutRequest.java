package com.example.FoodSave.payment.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record StripeCheckoutRequest(
        @NotNull Boolean useMaximumBonuses,
        @DecimalMin("0") BigDecimal bonusesToApply
) {
}
