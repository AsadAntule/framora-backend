package com.framora.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.framora.domain.NotificationType;
import com.framora.domain.Payment;
import com.framora.domain.PaymentStatus;
import com.framora.domain.Project;
import com.framora.domain.ProjectStatus;
import com.framora.payment.MockPaymentGateway;
import com.framora.payment.PaymentGateway;
import com.framora.repository.PaymentRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.web.dto.Dtos.OrderResponse;
import com.framora.web.dto.Dtos.PaymentResponse;
import com.framora.web.dto.Dtos.VerifyPaymentRequest;
import com.framora.web.error.ApiException;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * FR-21 and FR-22: payment through a gateway. A payment only counts as paid after the server has
 * checked a signature from the gateway: either the signed checkout result or the signed webhook.
 * What the browser claims on its own is never accepted (SRS 3.10, 4.4, 5.3).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository payments;
    private final AccessGuard guard;
    private final PaymentGateway gateway;
    private final NotificationService notifications;
    private final RealtimeService realtime;
    private final ObjectMapper objectMapper;

    /** FR-21: creates the gateway order for the agreed amount. Possible after approval, before payment. */
    @Transactional
    public OrderResponse createOrder(FramoraPrincipal caller, Long projectId) {
        Project project = guard.clientProject(caller, projectId);
        if (!FinalService.isPaymentRequired(project)) {
            throw ApiException.conflict("No payment is needed for this project.");
        }
        if (payments.existsByProjectIdAndStatus(projectId, PaymentStatus.PAID)) {
            throw ApiException.conflict("This project has already been paid.");
        }
        if (project.getStatus() != ProjectStatus.APPROVED) {
            throw ApiException.conflict("Please approve the final version before paying.");
        }
        long amountMinor = project.getAgreedAmount()
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        Optional<Payment> open = payments.findFirstByProjectIdAndStatusOrderByIdDesc(projectId, PaymentStatus.CREATED);
        if (open.isPresent() && open.get().getAmountMinor() == amountMinor
                && open.get().getCurrency().equals(project.getCurrency())
                && open.get().getProvider().equals(gateway.provider())) {
            return new OrderResponse(gateway.provider(), open.get().getGatewayOrderId(), amountMinor,
                    project.getCurrency(), gateway.publicKey());
        }
        PaymentGateway.OrderInfo order = gateway.createOrder(
                amountMinor, project.getCurrency(), "framora-" + projectId + "-" + System.currentTimeMillis());

        Payment payment = new Payment();
        payment.setProject(project);
        payment.setAmountMinor(amountMinor);
        payment.setCurrency(project.getCurrency());
        payment.setProvider(gateway.provider());
        payment.setGatewayOrderId(order.orderId());
        payment.setStatus(PaymentStatus.CREATED);
        payments.save(payment);

        return new OrderResponse(gateway.provider(), order.orderId(), amountMinor, project.getCurrency(), gateway.publicKey());
    }

    /** FR-22: verifies the signed result that the browser got from the gateway. */
    @Transactional
    public PaymentResponse verify(FramoraPrincipal caller, Long projectId, VerifyPaymentRequest request) {
        guard.clientProject(caller, projectId);
        Payment payment = requireOwnPayment(projectId, request.orderId());
        if (!gateway.verifyCheckoutSignature(request.orderId(), request.paymentId(), request.signature())) {
            throw ApiException.badRequest(
                    "The payment could not be verified. If money was deducted, it will be confirmed shortly.");
        }
        markPaid(payment, request.paymentId());
        return toResponse(payment);
    }

    /** Development only (mock gateway): pays the order of the calling client without moving any money. */
    @Transactional
    public PaymentResponse mockPay(FramoraPrincipal caller, Long projectId, String orderId) {
        if (!(gateway instanceof MockPaymentGateway mock)) {
            throw ApiException.notFound("Not available.");
        }
        guard.clientProject(caller, projectId);
        requireOwnPayment(projectId, orderId);
        String paymentId = "pay_mock_" + UUID.randomUUID().toString().replace("-", "");
        return verify(caller, projectId, new VerifyPaymentRequest(orderId, paymentId, mock.sign(orderId, paymentId)));
    }

    /**
     * Client submits a direct zero-fee transfer reference (e.g. UPI UTR or bank transfer ID).
     * Does NOT unlock download until the editor confirms receipt.
     */
    @Transactional
    public PaymentResponse submitDirect(FramoraPrincipal caller, Long projectId, String reference) {
        Project project = guard.clientProject(caller, projectId);
        if (!FinalService.isPaymentRequired(project)) {
            throw ApiException.conflict("No payment is needed for this project.");
        }
        if (payments.existsByProjectIdAndStatus(projectId, PaymentStatus.PAID)) {
            throw ApiException.conflict("This project has already been paid.");
        }
        if (project.getStatus() != ProjectStatus.APPROVED) {
            throw ApiException.conflict("Please approve the final version before submitting payment.");
        }
        String cleanRef = com.framora.util.TextSanitizer.cleanOrEmpty(reference);
        if (cleanRef.isBlank()) {
            throw ApiException.badRequest("Please enter your transaction ID or payment reference.");
        }
        long amountMinor = project.getAgreedAmount()
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        Payment payment = payments
                .findFirstByProjectIdAndStatusOrderByIdDesc(projectId, PaymentStatus.PENDING_CONFIRMATION)
                .orElseGet(() -> {
                    Payment p = new Payment();
                    p.setProject(project);
                    p.setProvider("direct");
                    p.setGatewayOrderId("direct_" + projectId + "_" + UUID.randomUUID().toString().replace("-", ""));
                    return p;
                });
        payment.setAmountMinor(amountMinor);
        payment.setCurrency(project.getCurrency());
        payment.setGatewayPaymentId(cleanRef);
        payment.setStatus(PaymentStatus.PENDING_CONFIRMATION);
        payments.save(payment);

        notifications.notifyEditor(
                project,
                NotificationType.PAYMENT_SUBMITTED,
                project.getClientName() + " submitted payment reference: " + cleanRef,
                payment.getId());
        PaymentResponse response = toResponse(payment);
        realtime.publish(projectId, "payment.submitted", response);
        return response;
    }

    /**
     * Editor confirms receipt of a direct zero-fee transfer (or marks offline payment settled),
     * unlocking the client's download immediately in real time.
     */
    @Transactional
    public PaymentResponse confirmDirect(FramoraPrincipal caller, Long projectId) {
        Project project = guard.editorProject(caller, projectId);
        if (!FinalService.isPaymentRequired(project)) {
            throw ApiException.conflict("No payment is needed for this project.");
        }
        if (payments.existsByProjectIdAndStatus(projectId, PaymentStatus.PAID)) {
            throw ApiException.conflict("This project has already been marked as paid.");
        }
        if (project.getStatus() != ProjectStatus.APPROVED) {
            throw ApiException.conflict("The client must approve a version before payment can be confirmed.");
        }
        long amountMinor = project.getAgreedAmount()
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        Payment payment = payments
                .findFirstByProjectIdAndStatusOrderByIdDesc(projectId, PaymentStatus.PENDING_CONFIRMATION)
                .orElseGet(() -> {
                    Payment p = new Payment();
                    p.setProject(project);
                    p.setAmountMinor(amountMinor);
                    p.setCurrency(project.getCurrency());
                    p.setProvider("direct");
                    p.setGatewayOrderId("direct_" + projectId + "_" + UUID.randomUUID().toString().replace("-", ""));
                    p.setGatewayPaymentId("Confirmed by editor");
                    return payments.save(p);
                });
        markPaid(payment, payment.getGatewayPaymentId());
        notifications.notifyClient(
                project,
                NotificationType.PAYMENT_VERIFIED,
                "Payment confirmed. Your final download is unlocked.",
                payment.getId());
        return toResponse(payment);
    }

    /**
     * Server to server call from the gateway. The signature over the raw body is checked first, so
     * nobody else can mark a payment as paid.
     */
    @Transactional
    public void handleWebhook(byte[] rawBody, String signature) {
        if (!gateway.verifyWebhookSignature(rawBody, signature)) {
            throw ApiException.badRequest("Invalid signature.");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (java.io.IOException e) {
            throw ApiException.badRequest("The request could not be read.");
        }
        String event = root.path("event").asText("");
        JsonNode entity = root.path("payload").path("payment").path("entity");
        String orderId = entity.path("order_id").asText("");
        if (orderId.isBlank()) {
            orderId = root.path("payload").path("order").path("entity").path("id").asText("");
        }
        String paymentId = entity.path("id").asText("");

        Optional<Payment> found = orderId.isBlank() ? Optional.empty() : payments.findByGatewayOrderId(orderId);
        if (found.isEmpty()) {
            log.warn("Webhook {} for unknown order '{}', ignored", event, orderId);
            return;
        }
        Payment payment = found.get();
        switch (event) {
            case "payment.captured", "order.paid" -> {
                if (entity.has("amount") && entity.path("amount").asLong() != payment.getAmountMinor()) {
                    log.error("Webhook amount {} does not match order {} ({}), not marking as paid",
                            entity.path("amount").asLong(), orderId, payment.getAmountMinor());
                    return;
                }
                markPaid(payment, paymentId.isBlank() ? payment.getGatewayPaymentId() : paymentId);
            }
            case "payment.failed" -> {
                if (payment.getStatus() != PaymentStatus.PAID) {
                    payment.setStatus(PaymentStatus.FAILED);
                }
            }
            default -> log.debug("Ignoring webhook event {}", event);
        }
    }

    // ------------------------------------------------------------------ helpers

    private Payment requireOwnPayment(Long projectId, String orderId) {
        return payments.findByGatewayOrderId(orderId)
                .filter(p -> p.getProject().getId().equals(projectId))
                .orElseThrow(() -> ApiException.notFound("Payment not found."));
    }

    /** Idempotent: webhook and browser verification may both arrive. */
    private void markPaid(Payment payment, String paymentId) {
        if (payment.getStatus() == PaymentStatus.PAID) {
            return;
        }
        payment.setStatus(PaymentStatus.PAID);
        payment.setGatewayPaymentId(paymentId);
        payment.setVerifiedAt(Instant.now());

        Project project = payment.getProject();
        if (project.getStatus() == ProjectStatus.APPROVED) {
            project.setStatus(ProjectStatus.PAID);
        }
        notifications.notifyEditor(
                project, NotificationType.PAYMENT_VERIFIED, "Payment received for " + project.getTitle() + ".", payment.getId());
        realtime.publish(project.getId(), "payment.verified", toResponse(payment));
    }

    private PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(
                payment.getGatewayOrderId(), payment.getStatus().name(), payment.getStatus() == PaymentStatus.PAID);
    }
}
