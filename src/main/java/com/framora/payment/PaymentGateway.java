package com.framora.payment;

/**
 * The payment gateway behind FR-21 and FR-22. Framora never sees card or bank details: the browser pays
 * the gateway directly, and the server only handles order ids, payment ids and signatures.
 */
public interface PaymentGateway {

    /** Short name stored with every payment, for example "razorpay". */
    String provider();

    /** Public key the browser needs to open the gateway checkout. Never the secret. */
    String publicKey();

    /** Creates an order at the gateway for the amount in the smallest currency unit (paise for INR). */
    OrderInfo createOrder(long amountMinor, String currency, String receipt);

    /** Checks the signature the gateway returned to the browser after the payment. */
    boolean verifyCheckoutSignature(String orderId, String paymentId, String signature);

    /** Checks the signature of a webhook (server to server) call over the raw request body. */
    boolean verifyWebhookSignature(byte[] rawBody, String signature);

    record OrderInfo(String orderId) {}
}
