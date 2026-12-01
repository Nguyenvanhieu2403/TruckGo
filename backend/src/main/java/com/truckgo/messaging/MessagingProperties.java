package com.truckgo.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Outbound e-mail and SMS. Each channel has a provider:
 * <ul>
 *   <li>e-mail: {@code log} (development: the message is written to the application log), {@code sendgrid},
 *   {@code resend} or {@code none};</li>
 *   <li>SMS: {@code log}, {@code esms} (eSMS.vn), {@code twilio} or {@code none}.</li>
 * </ul>
 * {@code none} drops messages (with a warning); features that need the channel tell the user it is unavailable.
 */
@ConfigurationProperties("app.messaging")
public record MessagingProperties(Email email, Sms sms) {
    public MessagingProperties {
        if (email == null) email = new Email(null, null, null, null);
        if (sms == null) sms = new Sms(null, null, null, null, null, null, null);
    }

    public record Email(String provider, String apiKey, String from, String fromName) {
        public String providerName() { return provider == null || provider.isBlank() ? "log" : provider.trim().toLowerCase(java.util.Locale.ROOT); }
    }

    /**
     * apiKey/apiSecret: eSMS ApiKey/SecretKey or Twilio Account SID/Auth Token. sender: eSMS brand name or Twilio
     * "from" number. smsType: eSMS SmsType (2 = brand name customer care).
     */
    public record Sms(String provider, String apiKey, String apiSecret, String sender, String smsType, String baseUrl, Boolean sandbox) {
        public String providerName() { return provider == null || provider.isBlank() ? "log" : provider.trim().toLowerCase(java.util.Locale.ROOT); }
    }
}
