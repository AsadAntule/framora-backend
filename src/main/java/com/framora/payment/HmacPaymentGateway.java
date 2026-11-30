package com.framora.payment;

import com.framora.config.AppProperties;
import com.framora.util.HmacUtil;
import java.util.Locale;

/**
 * Signature checks shared by the gateways. Razorpay signs the checkout result with
 * HMAC-SHA256(orderId + "|" + paymentId, keySecret) and a webhook body with HMAC-SHA256(body, webhookSecret).
 */
public abstract class HmacPaymentGateway implements PaymentGateway {

    protected final AppProperties.Payment config;

    protected HmacPaymentGateway(AppProperties props) {
        this.config = props.payment();
    }

    @Override
    public String publicKey() {
        return config.keyId();
    }

    @Override
    public boolean verifyCheckoutSignature(String orderId, String paymentId, String signature) {
        if (orderId == null || paymentId == null || signature == null) {
            return false;
        }
        String expected = HmacUtil.hmacSha256Hex(config.keySecret(), orderId + "|" + paymentId);
        return HmacUtil.constantTimeEquals(expected, signature.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean verifyWebhookSignature(byte[] rawBody, String signature) {
        if (rawBody == null || signature == null) {
            return false;
        }
        String expected = HmacUtil.hmacSha256Hex(config.webhookSecret(), rawBody);
        return HmacUtil.constantTimeEquals(expected, signature.trim().toLowerCase(Locale.ROOT));
    }
}
