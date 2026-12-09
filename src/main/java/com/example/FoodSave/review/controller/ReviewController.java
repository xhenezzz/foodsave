package com.example.FoodSave.review.controller;

import com.example.FoodSave.review.dto.CreateReviewRequest;
import com.example.FoodSave.review.dto.ReviewResponse;
import com.example.FoodSave.review.service.ReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    // CUSTOMER — оставить отзыв
    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<ReviewResponse> createReview(
            @RequestBody CreateReviewRequest request
    ) {
        return ResponseEntity.ok(
                reviewService.createReview(request)
        );
    }

    // BUSINESS — посмотреть отзывы своего бизнеса
    @GetMapping("/my")
    @PreAuthorize("hasRole('BUSINESS')")
    public ResponseEntity<List<ReviewResponse>> getMyReviews() {
        return ResponseEntity.ok(
                reviewService.getMyReviews()
        );
    }

    // CUSTOMER — order IDs that already have a review
    @GetMapping("/my/order-ids")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<List<UUID>> getMyReviewedOrderIds() {
        return ResponseEntity.ok(reviewService.getMyReviewedOrderIds());
    }

    // BUSINESS — посмотреть рейтинг своего бизнеса
    @GetMapping("/my/rating")
    @PreAuthorize("hasRole('BUSINESS')")
    public ResponseEntity<Double> getMyRating() {
        return ResponseEntity.ok(
                reviewService.getMyRating()
        );
    }
}