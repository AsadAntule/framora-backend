package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.PaymentService;
import com.framora.web.dto.Dtos.DirectPaymentRequest;
import com.framora.web.dto.Dtos.MockPayRequest;
import com.framora.web.dto.Dtos.OrderResponse;
import com.framora.web.dto.Dtos.PaymentResponse;
import com.framora.web.dto.Dtos.VerifyPaymentRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** FR-21, FR-22: payment through the gateway. Card details never reach this server. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService payments;

    /** Creates the gateway order. The browser then opens the gateway checkout with the returned order id. */
    @PostMapping("/projects/{projectId}/payments/order")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse createOrder(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return payments.createOrder(caller, projectId);
    }

    /** The browser sends the signed result of the gateway. Only a valid signature counts as paid. */
    @PostMapping("/projects/{projectId}/payments/verify")
    public PaymentResponse verify(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @Valid @RequestBody VerifyPaymentRequest request) {
        return payments.verify(caller, projectId, request);
    }

    /** Development only. Answers 404 when a real gateway is configured. */
    @PostMapping("/projects/{projectId}/payments/mock-pay")
    public PaymentResponse mockPay(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @Valid @RequestBody MockPayRequest request) {
        return payments.mockPay(caller, projectId, request.orderId());
    }

    /** Client submits a direct zero-fee UPI / bank transfer reference for editor confirmation. */
    @PostMapping("/projects/{projectId}/payments/direct")
    public PaymentResponse submitDirect(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @Valid @RequestBody DirectPaymentRequest request) {
        return payments.submitDirect(caller, projectId, request.reference());
    }

    /** Editor confirms receipt of direct transfer and unlocks final download in real time. */
    @PostMapping("/projects/{projectId}/payments/confirm-direct")
    public PaymentResponse confirmDirect(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId) {
        return payments.confirmDirect(caller, projectId);
    }

    /** Signed callback from the gateway (SRS 4.4). Public, but every call is checked against its signature. */
    @PostMapping("/payments/webhook")
    public ResponseEntity<Void> webhook(
            @RequestBody byte[] body,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        payments.handleWebhook(body, signature);
        return ResponseEntity.ok().build();
    }
}
