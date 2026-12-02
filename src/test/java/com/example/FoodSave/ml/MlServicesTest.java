package com.example.FoodSave.ml;

import com.example.FoodSave.auth.cfg.UserPrincipal;
import com.example.FoodSave.auth.entity.City;
import com.example.FoodSave.auth.entity.Role;
import com.example.FoodSave.auth.entity.User;
import com.example.FoodSave.business.entity.BusinessProfile;
import com.example.FoodSave.business.repo.BusinessProfileRepository;
import com.example.FoodSave.foodlisting.dto.FoodListingResponse;
import com.example.FoodSave.foodlisting.entity.FoodCategory;
import com.example.FoodSave.foodlisting.entity.FoodListing;
import com.example.FoodSave.foodlisting.repo.FoodListingRepository;
import com.example.FoodSave.foodlisting.service.FoodListingService;
import com.example.FoodSave.ml.recommend.CollaborativeRecommender.Reason;
import com.example.FoodSave.ml.recommend.PersonalRecommendationService;
import com.example.FoodSave.ml.sellthrough.SellThroughRequest;
import com.example.FoodSave.ml.sellthrough.SellThroughService;
import com.example.FoodSave.order.repository.OrderRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MlServicesTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 3, 18, 0);

    private final FoodListingRepository listings = mock(FoodListingRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final BusinessProfileRepository businesses = mock(BusinessProfileRepository.class);
    private final FoodListingService listingService = mock(FoodListingService.class);

    private User signIn(Role role) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setRole(role);
        user.setCity(City.ALMATY);
        var principal = new UserPrincipal(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return user;
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    private static FoodListing closed(BusinessProfile business, int remaining) {
        FoodListing listing = new FoodListing();
        listing.setId(UUID.randomUUID());
        listing.setBusiness(business);
        listing.setCategory(FoodCategory.BAKERY);
        listing.setOriginalPrice(new BigDecimal("2000"));
        listing.setFoodSavePrice(new BigDecimal("900"));
        listing.setQuantity(remaining);
        listing.setPickupStart(START.minusDays(3));
        listing.setPickupEnd(START.minusDays(3).plusHours(2));
        return listing;
    }

    @Test
    void trainingRowsRebuildTheInitialStockFromOrders() {
        BusinessProfile business = new BusinessProfile();
        business.setId(UUID.randomUUID());
        FoodListing soldOut = closed(business, 0);
        FoodListing leftovers = closed(business, 2);
        FoodListing neverStocked = closed(business, 0);
        when(listings.findClosedForTraining(any())).thenReturn(List.of(soldOut, leftovers, neverStocked));
        when(orders.soldUnitsByListing(SellThroughService.DEMAND_STATUSES)).thenReturn(List.of(
                new Object[]{soldOut.getId(), 4L}, new Object[]{leftovers.getId(), 3L}));

        var rows = new SellThroughService(listings, orders, businesses).retrain();
        assertEquals(2, rows.samples(), "a listing with no stock at all is skipped");
        assertEquals(0.5, rows.positiveRate());
    }

    @Test
    void forecastValidatesTheDraftAndUsesTheSellersHistory() {
        User owner = signIn(Role.BUSINESS);
        BusinessProfile business = new BusinessProfile();
        business.setId(UUID.randomUUID());
        when(businesses.findByUserId(owner.getId())).thenReturn(Optional.of(business));
        var service = new SellThroughService(listings, orders, businesses);

        var forecast = service.forecast(new SellThroughRequest(null, new BigDecimal("2000"), new BigDecimal("1000"), 5,
                START, START.plusHours(3)));
        assertEquals(50, forecast.currentDiscountPercent());
        assertEquals("PRIOR", forecast.source());
        assertTrue(forecast.probability() > 0 && forecast.probability() < 1);

        var noDiscount = assertThrows(ResponseStatusException.class, () -> service.forecast(new SellThroughRequest(
                FoodCategory.BAKERY, new BigDecimal("1000"), new BigDecimal("1000"), 5, START, START.plusHours(3))));
        assertEquals(400, noDiscount.getStatusCode().value());
        var backwards = assertThrows(ResponseStatusException.class, () -> service.forecast(new SellThroughRequest(
                FoodCategory.BAKERY, new BigDecimal("1000"), new BigDecimal("500"), 5, START, START.minusHours(1))));
        assertEquals(400, backwards.getStatusCode().value());
    }

    @Test
    void personalPicksComeFromTheCustomersCityCatalogue() {
        User me = signIn(Role.CUSTOMER);
        UUID bakeryId = UUID.randomUUID();
        BusinessProfile bakery = new BusinessProfile();
        bakery.setId(bakeryId);
        FoodListing bread = closed(bakery, 3);
        FoodListingResponse breadCard = mock(FoodListingResponse.class);
        when(breadCard.getId()).thenReturn(bread.getId());
        when(breadCard.getCategory()).thenReturn(FoodCategory.BAKERY);
        when(breadCard.getRecommendationScore()).thenReturn(60.0);
        when(listingService.getActiveListings("ALMATY")).thenReturn(List.of(breadCard));
        when(listings.findAllById(any())).thenReturn(List.of(bread));
        when(orders.interactions(SellThroughService.DEMAND_STATUSES)).thenReturn(List.<Object[]>of(
                new Object[]{me.getId(), bakeryId, "Пекарня", FoodCategory.BAKERY},
                new Object[]{me.getId(), bakeryId, "Пекарня", FoodCategory.BAKERY}));

        var response = new PersonalRecommendationService(listingService, listings, orders).recommend("ALMATY", 50);
        assertTrue(response.personalized());
        assertEquals(1, response.items().size());
        assertSame(breadCard, response.items().get(0).listing());
        assertEquals(Reason.REPEAT, response.items().get(0).reason());
        assertEquals("Пекарня", response.items().get(0).reasonDetail());
    }

    @Test
    void emptyCatalogueGivesNoPicks() {
        signIn(Role.CUSTOMER);
        when(listingService.getActiveListings(null)).thenReturn(List.of());
        var response = new PersonalRecommendationService(listingService, listings, orders).recommend(null, 4);
        assertFalse(response.personalized());
        assertTrue(response.items().isEmpty());
        verifyNoInteractions(orders);
    }
}
