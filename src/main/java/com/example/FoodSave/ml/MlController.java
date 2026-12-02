package com.example.FoodSave.ml;

import com.example.FoodSave.ml.recommend.PersonalRecommendationService;
import com.example.FoodSave.ml.sellthrough.SellThroughModel;
import com.example.FoodSave.ml.sellthrough.SellThroughRequest;
import com.example.FoodSave.ml.sellthrough.SellThroughService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Machine-learning endpoints: sell-through forecast, personal picks and model status. */
@RestController
@RequestMapping("/api/ml")
@RequiredArgsConstructor
public class MlController {
    private final SellThroughService sellThroughService;
    private final PersonalRecommendationService recommendationService;

    @PostMapping("/sell-through")
    @PreAuthorize("hasRole('BUSINESS')")
    public SellThroughModel.Forecast forecast(@Valid @RequestBody SellThroughRequest request) {
        return sellThroughService.forecast(request);
    }

    @GetMapping("/recommendations")
    @PreAuthorize("hasRole('CUSTOMER')")
    public PersonalRecommendationService.Response recommendations(
            @RequestParam(required = false) String city,
            @RequestParam(defaultValue = "6") int limit) {
        return recommendationService.recommend(city, limit);
    }

    @GetMapping("/model")
    @PreAuthorize("hasRole('ADMIN')")
    public SellThroughModel.Status model() {
        return sellThroughService.status();
    }

    @PostMapping("/model/retrain")
    @PreAuthorize("hasRole('ADMIN')")
    public SellThroughModel.Status retrain() {
        return sellThroughService.retrain();
    }
}
