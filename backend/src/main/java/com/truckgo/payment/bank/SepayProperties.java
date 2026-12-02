package com.truckgo.payment.bank;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * app.sepay: SePay (sepay.vn) bank-statement webhook. apiKey is the key set on the webhook in SePay's dashboard
 * ("Authorization: Apikey ..."); the webhook is refused while it is blank. accountNumber, when set, ignores
 * transactions of other linked accounts. Webhook URL: {backend}/api/v1/payments/sepay/webhook.
 */
@ConfigurationProperties("app.sepay")
public record SepayProperties(String apiKey, String accountNumber) {
    boolean enabled() { return apiKey != null && !apiKey.isBlank(); }
}
