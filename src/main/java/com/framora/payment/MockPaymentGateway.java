package com.framora.payment;

import com.framora.config.AppProperties;
import com.framora.util.HmacUtil;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Development gateway: no money moves. It signs exactly like the real one, so the full verify path is
 * exercised. {@link com.framora.config.StartupChecks} refuses to start in production mode with it.
 */
@Component
@ConditionalOnProperty(name = "framora.payment.provider", havingValue = "mock", matchIfMissing = true)
public class MockPaymentGateway extends HmacPaymentGateway {

    public MockPaymentGateway(AppProperties props) {
        super(props);
    }

    @Override
    public String provider() {
        return "mock";
    }

    @Override
    public OrderInfo createOrder(long amountMinor, String currency, String receipt) {
        return new OrderInfo("order_mock_" + UUID.randomUUID().toString().replace("-", ""));
    }

    /** What a real gateway would return to the browser after a successful payment. */
    public String sign(String orderId, String paymentId) {
        return HmacUtil.hmacSha256Hex(config.keySecret(), orderId + "|" + paymentId);
    }
}
