package com.example.FoodSave.payment.service;

import com.example.FoodSave.auth.cfg.CurrentUser;
import com.example.FoodSave.auth.cfg.UserPrincipal;
import com.example.FoodSave.auth.entity.Role;
import com.example.FoodSave.auth.entity.User;
import com.example.FoodSave.auth.repo.UserRepository;
import com.example.FoodSave.foodlisting.service.ListingRules;
import com.example.FoodSave.loyalty.LoyaltyService;
import com.example.FoodSave.order.entity.Order;
import com.example.FoodSave.order.entity.OrderStatus;
import com.example.FoodSave.order.repository.OrderRepository;
import com.example.FoodSave.payment.dto.PaymentResponse;
import com.example.FoodSave.payment.dto.StripeCheckoutSessionResponse;
import com.example.FoodSave.payment.entity.Payment;
import com.example.FoodSave.payment.entity.PaymentStatus;
import com.example.FoodSave.payment.repo.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stripe.Stripe;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.Refund;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.RefundCreateParams;
import com.stripe.param.checkout.SessionCreateParams;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class StripePaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final LoyaltyService loyaltyService;

    @Value("${foodsave.payments.stripe.secret-key:}")
    private String secretKey;

    @Value("${foodsave.payments.stripe.webhook-secret:}")
    private String webhookSecret;

    @Value("${foodsave.payments.stripe.currency:kzt}")
    private String configuredCurrency;

    @Value("${foodsave.payments.stripe.frontend-url:http://localhost:5173}")
    private String frontendUrl;

    @Transactional
    public StripeCheckoutSessionResponse startCheckout(UUID orderId, Integer requestedBonusPoints) {
        configureStripe();
        Order order = ownedCustomerOrder(orderId);
        validatePayable(order);
        if (requestedBonusPoints != null && requestedBonusPoints < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Количество бонусов для оплаты заказа не может быть отрицательным");
        }

        String currency = configuredCurrency.trim().toLowerCase(Locale.ROOT);
        if (!"kzt".equals(currency)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "FoodSave хранит цены в KZT. Не меняй STRIPE_CURRENCY без отдельной конвертации цен.");
        }
        if (toMinorUnits(order.getTotalPrice()) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Сумма заказа должна быть больше нуля");
        }

        User user = userRepository.findByIdForUpdate(order.getUser().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Пользователь не найден"));
        Payment payment = paymentRepository.findByOrderId(orderId).orElse(null);
        if (payment != null && payment.getStatus() == PaymentStatus.SUCCESS) {
            return toCheckoutResponse(payment, null);
        }

        Long otherPendingBonusPoints = paymentRepository.sumReservedBonusPointsByUserIdExcludingOrder(
                user.getId(), orderId);
        int availableBonusPoints = (int) Math.max(0L,
                (long) orZero(user.getFoodPoints()) - (otherPendingBonusPoints == null ? 0 : otherPendingBonusPoints));
        int bonusPoints = bonusesToApply(user, order.getTotalPrice(), requestedBonusPoints, availableBonusPoints);

        if (payment != null && payment.getStatus() == PaymentStatus.PENDING
                && payment.getStripeCheckoutSessionId() != null) {
            try {
                Session existingSession = Session.retrieve(payment.getStripeCheckoutSessionId());
                if ("complete".equals(existingSession.getStatus())
                        && "paid".equals(existingSession.getPaymentStatus())) {
                    applySuccessfulSession(existingSession);
                    Payment refreshed = paymentRepository.findByOrderId(orderId).orElse(payment);
                    return toCheckoutResponse(refreshed, null);
                }
                if ("open".equals(existingSession.getStatus())) {
                    if (payment.getBonusPoints() != null
                            && payment.getBonusPoints() == bonusPoints
                            && existingSession.getClientSecret() != null) {
                        return toCheckoutResponse(payment, existingSession.getClientSecret());
                    }
                    existingSession.expire();
                }
                payment.setStatus(PaymentStatus.FAILED);
            } catch (StripeException exception) {
                log.error("Unable to retrieve existing Stripe Checkout Session {}",
                        payment.getStripeCheckoutSessionId(), exception);
                throw stripeUnavailable(exception);
            }
        }

        BigDecimal paymentAmount = order.getTotalPrice().subtract(BigDecimal.valueOf(bonusPoints));
        if (paymentAmount.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Сумма оплаты через Stripe должна быть больше нуля");
        }
        long amountMinor = toMinorUnits(paymentAmount);

        if (payment == null) {
            payment = new Payment();
            payment.setOrder(order);
        }

        payment.setAmount(paymentAmount);
        payment.setBonusPoints(bonusPoints);
        payment.setCurrency(currency.toUpperCase(Locale.ROOT));
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCreatedAt(almatyNow());
        payment.setStripeCheckoutSessionId(null);
        payment.setStripePaymentIntentId(null);
        payment = paymentRepository.saveAndFlush(payment);

        String returnUrl = frontendUrl.replaceAll("/+$", "")
                + "/orders?payment=return&orderId=" + orderId
                + "&session_id={CHECKOUT_SESSION_ID}";

        SessionCreateParams.LineItem.PriceData.ProductData productData =
                SessionCreateParams.LineItem.PriceData.ProductData.builder()
                        .setName(order.getListing().getTitle() + " × " + order.getQuantity())
                        .build();
        SessionCreateParams.LineItem.PriceData priceData =
                SessionCreateParams.LineItem.PriceData.builder()
                        .setCurrency(currency)
                        .setUnitAmount(amountMinor)
                        .setProductData(productData)
                        .build();
        SessionCreateParams.LineItem lineItem = SessionCreateParams.LineItem.builder()
                .setQuantity(1L)
                .setPriceData(priceData)
                .build();

        SessionCreateParams params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setUiMode(SessionCreateParams.UiMode.EMBEDDED_PAGE)
                .setRedirectOnCompletion(SessionCreateParams.RedirectOnCompletion.ALWAYS)
                .setReturnUrl(returnUrl)
                .setLocale(SessionCreateParams.Locale.RU)
                .setCustomerEmail(order.getUser().getEmail())
                .addAllowedPaymentMethodType(SessionCreateParams.AllowedPaymentMethodType.CARD)
                .setClientReferenceId(orderId.toString())
                .putMetadata("foodsave_order_id", orderId.toString())
                .putMetadata("foodsave_payment_id", payment.getId().toString())
                .addLineItem(lineItem)
                .build();

        try {
            Session session = Session.create(params);
            payment.setStripeCheckoutSessionId(session.getId());
            paymentRepository.save(payment);
            if (session.getClientSecret() == null || session.getClientSecret().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "Stripe не вернул секрет встроенной Checkout-сессии");
            }
            return toCheckoutResponse(payment, session.getClientSecret());
        } catch (StripeException exception) {
            log.error("Stripe Checkout Session creation failed for order {}", orderId, exception);
            throw checkoutSessionCreationError(exception);
        }
    }

    @Transactional
    public PaymentResponse getPaymentStatus(UUID orderId) {
        Order order = ownedCustomerOrder(orderId);
        Payment payment = paymentRepository.findByOrderId(order.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Платёж для этого заказа ещё не создан"));
        if (payment.getStatus() == PaymentStatus.PENDING
                && payment.getStripeCheckoutSessionId() != null) {
            configureStripe();
            try {
                Session session = Session.retrieve(payment.getStripeCheckoutSessionId());
                if ("complete".equals(session.getStatus()) && "paid".equals(session.getPaymentStatus())) {
                    applySuccessfulSession(session);
                    payment = paymentRepository.findByOrderId(order.getId()).orElse(payment);
                } else if ("expired".equals(session.getStatus())) {
                    markSessionFailed(session.getId());
                    payment = paymentRepository.findByOrderId(order.getId()).orElse(payment);
                }
            } catch (StripeException exception) {
                log.error("Unable to reconcile Stripe Checkout Session {}",
                        payment.getStripeCheckoutSessionId(), exception);
                throw stripeUnavailable(exception);
            }
        }
        return toPaymentResponse(payment);
    }

    @Transactional
    public void handleWebhook(String payload, String signature) {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Stripe webhook secret не настроен");
        }

        final Event event;
        try {
            event = Webhook.constructEvent(payload, signature, webhookSecret);
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Некорректная подпись Stripe webhook", exception);
        }

        final JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректное тело webhook", exception);
        }
        JsonNode sessionObject = root.path("data").path("object");
        String sessionId = sessionObject.path("id").asText("");
        String foodSavePaymentId = sessionObject.path("metadata").path("foodsave_payment_id").asText("");
        if (sessionId.isBlank() || foodSavePaymentId.isBlank()
                || !event.getType().startsWith("checkout.session.")) {
            return;
        }

        switch (event.getType()) {
            case "checkout.session.completed", "checkout.session.async_payment_succeeded" -> {
                configureStripe();
                try {
                    applySuccessfulSession(Session.retrieve(sessionId));
                } catch (StripeException exception) {
                    log.error("Could not retrieve Stripe Checkout Session {}", sessionId, exception);
                    throw stripeUnavailable(exception);
                }
            }
            case "checkout.session.async_payment_failed", "checkout.session.expired" -> markSessionFailed(sessionId);
            default -> {
            }
        }
    }

    @Transactional
    @Scheduled(fixedRate = 60000)
    public void expireSessionsForExpiredOrders() {
        if (secretKey == null || secretKey.isBlank()) return;
        configureStripe();
        LocalDateTime now = almatyNow();
        List<Payment> pending = paymentRepository
                .findByStatusAndStripeCheckoutSessionIdIsNotNull(PaymentStatus.PENDING);

        for (Payment candidate : pending) {
            Order order = orderRepository.findByIdForUpdate(candidate.getOrder().getId()).orElse(null);
            if (order != null && order.getStatus() == OrderStatus.RESERVED
                    && now.isBefore(order.getExpiresAt()) && now.isBefore(order.getPickupEnd())) {
                continue;
            }
            if (order != null) {
                userRepository.findByIdForUpdate(order.getUser().getId())
                        .orElseThrow(() -> new IllegalStateException("User for pending payment was not found"));
            }
            Payment payment = paymentRepository.findByStripeCheckoutSessionIdForUpdate(
                    candidate.getStripeCheckoutSessionId()).orElse(null);
            if (payment == null || payment.getStatus() != PaymentStatus.PENDING) continue;
            try {
                Session session = Session.retrieve(payment.getStripeCheckoutSessionId());
                if ("complete".equals(session.getStatus()) && "paid".equals(session.getPaymentStatus())) {
                    applySuccessfulSession(session);
                } else {
                    if ("open".equals(session.getStatus())) session.expire();
                    payment.setStatus(PaymentStatus.FAILED);
                    paymentRepository.save(payment);
                }
            } catch (StripeException exception) {
                log.warn("Could not expire stale Stripe session {}", payment.getStripeCheckoutSessionId(), exception);
            }
        }
    }

    private void applySuccessfulSession(Session session) throws StripeException {
        Payment paymentSnapshot = paymentRepository.findByStripeCheckoutSessionId(session.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "Payment row for Stripe session " + session.getId() + " is not committed yet"));
        Order order = orderRepository.findByIdForUpdate(paymentSnapshot.getOrder().getId())
                .orElseThrow(() -> new IllegalStateException("Order for Stripe payment was not found"));
        User user = userRepository.findByIdForUpdate(order.getUser().getId())
                .orElseThrow(() -> new IllegalStateException("User for Stripe payment was not found"));
        Payment payment = paymentRepository.findByStripeCheckoutSessionIdForUpdate(session.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "Payment row for Stripe session " + session.getId() + " disappeared"));
        if (payment.getStatus() == PaymentStatus.SUCCESS) return;
        if (!"paid".equals(session.getPaymentStatus())) return;
        boolean amountMatches = session.getAmountTotal() != null
                && session.getAmountTotal() == toMinorUnits(payment.getAmount());
        boolean currencyMatches = session.getCurrency() != null
                && session.getCurrency().equalsIgnoreCase(payment.getCurrency());
        boolean orderStillPayable = order.getStatus() == OrderStatus.RESERVED
                && almatyNow().isBefore(order.getExpiresAt())
                && almatyNow().isBefore(order.getPickupEnd())
                && order.getListing().getExpiresAt().isAfter(almatyNow())
                && ListingRules.safeForPickup(order.getListing().getProductExpiresAt(), almatyNow());
        boolean bonusBalanceMatches = orZero(user.getFoodPoints()) >= orZero(payment.getBonusPoints());

        if (!amountMatches || !currencyMatches || !orderStillPayable || !bonusBalanceMatches) {
            refundAndFail(session, payment, order.getId());
            return;
        }

        loyaltyService.subtractPoints(user, orZero(payment.getBonusPoints()));
        payment.setStripePaymentIntentId(session.getPaymentIntent());
        payment.setStatus(PaymentStatus.SUCCESS);
        paymentRepository.save(payment);
    }

    private void refundAndFail(Session session, Payment payment, UUID orderId) throws StripeException {
        String paymentIntentId = session.getPaymentIntent();
        if (paymentIntentId == null || paymentIntentId.isBlank()) {
            throw new IllegalStateException("Paid Stripe session has no PaymentIntent; manual reconciliation is required");
        }
        RefundCreateParams refundParams = RefundCreateParams.builder()
                .setPaymentIntent(paymentIntentId)
                .putMetadata("foodsave_order_id", orderId.toString())
                .putMetadata("foodsave_reason", "order_unavailable_or_amount_mismatch")
                .build();
        RequestOptions options = RequestOptions.builder()
                .setIdempotencyKey("foodsave-refund-" + session.getId())
                .build();
        Refund.create(refundParams, options);
        payment.setStripePaymentIntentId(paymentIntentId);
        payment.setStatus(PaymentStatus.FAILED);
        paymentRepository.save(payment);
        log.warn("Stripe payment for unavailable order {} was automatically refunded", orderId);
    }

    private void markSessionFailed(String sessionId) {
        paymentRepository.findByStripeCheckoutSessionIdForUpdate(sessionId).ifPresent(payment -> {
            if (payment.getStatus() != PaymentStatus.SUCCESS) {
                payment.setStatus(PaymentStatus.FAILED);
                paymentRepository.save(payment);
            }
        });
    }

    private Order ownedCustomerOrder(UUID orderId) {
        UserPrincipal principal = CurrentUser.get();
        if (principal.getRole() != Role.CUSTOMER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Оплата доступна только покупателю");
        }
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Заказ не найден"));
        if (!order.getUser().getId().equals(principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Чужой заказ оплачивать нельзя");
        }
        return order;
    }

    private void validatePayable(Order order) {
        LocalDateTime now = almatyNow();
        if (order.getStatus() != OrderStatus.RESERVED
                || !now.isBefore(order.getExpiresAt())
                || !now.isBefore(order.getPickupEnd())
                || !order.getListing().getExpiresAt().isAfter(now)
                || !ListingRules.safeForPickup(order.getListing().getProductExpiresAt(), now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Срок оплаты или годности предложения истёк");
        }
    }

    private void configureStripe() {
        if (secretKey == null || secretKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Stripe не настроен: добавь STRIPE_SECRET_KEY в .env backend");
        }
        Stripe.apiKey = secretKey;
    }

    private long toMinorUnits(BigDecimal amount) {
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY)
                    .movePointRight(2)
                    .longValueExact();
        } catch (ArithmeticException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Сумма заказа должна содержать не более двух знаков после запятой", exception);
        }
    }

    private StripeCheckoutSessionResponse toCheckoutResponse(Payment payment, String clientSecret) {
        return new StripeCheckoutSessionResponse(payment.getId(), payment.getOrder().getId(),
                payment.getAmount(), payment.getCurrency(), payment.getStatus(), clientSecret);
    }

    private PaymentResponse toPaymentResponse(Payment payment) {
        return new PaymentResponse(payment.getId(), payment.getOrder().getId(),
                payment.getAmount(), payment.getStatus(), payment.getCreatedAt());
    }

    private ResponseStatusException stripeUnavailable(StripeException exception) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Stripe временно не смог обработать платёж. Попробуй ещё раз.", exception);
    }

    ResponseStatusException checkoutSessionCreationError(StripeException exception) {
        String message = exception.getMessage();
        if (exception instanceof InvalidRequestException && message != null
                && message.toLowerCase(Locale.ROOT).contains("must convert to at least 50 cents")) {
            return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Сумма заказа слишком мала для Stripe: минимальный платёж — эквивалент 0,50 USD. "
                            + "Если сумма заказа ниже минимума, оплата картой для него недоступна.",
                    exception);
        }
        return stripeUnavailable(exception);
    }

    private LocalDateTime almatyNow() {
        return LocalDateTime.now(ZoneId.of("Asia/Almaty"));
    }

    int bonusesToApply(User user, BigDecimal orderTotal, Integer requestedBonusPoints, int availableBonusPoints) {
        int redemptionPercentage = loyaltyService.calculateBonusRedemptionPercentage(user);
        BigDecimal levelLimit = orderTotal
                .multiply(BigDecimal.valueOf(redemptionPercentage))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN);
        int maximumAllowed = levelLimit.min(BigDecimal.valueOf(availableBonusPoints)).intValueExact();
        if (requestedBonusPoints == null) {
            return maximumAllowed;
        }
        if (requestedBonusPoints > maximumAllowed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Можно применить не больше " + maximumAllowed + " бонусов");
        }
        return requestedBonusPoints;
    }

    private int orZero(Integer value) {
        return value == null ? 0 : value;
    }
}
