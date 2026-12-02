package com.example.FoodSave.ml;

import com.example.FoodSave.ml.sellthrough.SellThroughService;
import com.example.FoodSave.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the ML training queries against the real PostgreSQL schema. Read-only and rolled back. */
@SpringBootTest
@Transactional
class MlQueriesIntegrationTest {
    @Autowired
    SellThroughService sellThroughService;
    @Autowired
    OrderRepository orderRepository;

    @Test
    void trainingRunsOnTheRealSchema() {
        var status = sellThroughService.retrain();
        assertTrue(status.source().equals("PRIOR") || status.source().equals("TRAINED"));
        assertTrue(status.samples() >= 0);
        assertNotNull(status.trainedAt());
        assertFalse(status.weights().isEmpty());
        assertEquals(status.source(), sellThroughService.status().source());
    }

    @Test
    void interactionQueriesRun() {
        assertNotNull(orderRepository.interactions(SellThroughService.DEMAND_STATUSES));
        assertNotNull(orderRepository.soldUnitsByListing(SellThroughService.DEMAND_STATUSES));
    }
}
