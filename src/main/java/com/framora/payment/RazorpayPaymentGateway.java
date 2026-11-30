package com.framora.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.framora.config.AppProperties;
import com.framora.web.error.ApiException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Razorpay Orders API. Use test keys (rzp_test_...) during development. */
@Slf4j
@Component
@ConditionalOnProperty(name = "framora.payment.provider", havingValue = "razorpay")
public class RazorpayPaymentGateway extends HmacPaymentGateway {

    private static final URI ORDERS_URL = URI.create("https://api.razorpay.com/v1/orders");

    private final ObjectMapper objectMapper;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public RazorpayPaymentGateway(AppProperties props, ObjectMapper objectMapper) {
        super(props);
        this.objectMapper = objectMapper;
    }

    @Override
    public String provider() {
        return "razorpay";
    }

    @Override
    public OrderInfo createOrder(long amountMinor, String currency, String receipt) {
        try {
            String credentials = config.keyId() + ":" + config.keySecret();
            String body = objectMapper.writeValueAsString(
                    Map.of("amount", amountMinor, "currency", currency, "receipt", receipt));
            HttpRequest request = HttpRequest.newBuilder(ORDERS_URL)
                    .timeout(Duration.ofSeconds(20))
                    .header(
                            "Authorization",
                            "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                log.error("Razorpay refused the order, status {}: {}", response.statusCode(), response.body());
                throw ApiException.badGateway("The payment service is not available right now. Please try again.");
            }
            JsonNode json = objectMapper.readTree(response.body());
            String id = json.path("id").asText("");
            if (id.isBlank()) {
                throw ApiException.badGateway("The payment service is not available right now. Please try again.");
            }
            return new OrderInfo(id);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.badGateway("The payment service is not available right now. Please try again.");
        } catch (IOException e) {
            // includes JsonProcessingException and network errors
            log.error("Could not reach Razorpay", e);
            throw ApiException.badGateway("The payment service is not available right now. Please try again.");
        }
    }
}
