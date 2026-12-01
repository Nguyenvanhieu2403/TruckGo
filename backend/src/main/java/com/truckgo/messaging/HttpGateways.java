package com.truckgo.messaging;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/** HTTP providers. Credentials are only sent in headers/bodies and are never logged. */
final class HttpGateways {
    private HttpGateways() { }

    static RestClient client(String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    private static String require(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " must be configured");
        return value.trim();
    }

    /** SendGrid v3 Mail Send API. */
    static final class SendGrid implements MessageGateway {
        private final RestClient http;
        private final String apiKey;
        private final String from;
        private final String fromName;

        SendGrid(MessagingProperties.Email config, RestClient http) {
            this.apiKey = require(config.apiKey(), "EMAIL_API_KEY");
            this.from = require(config.from(), "EMAIL_FROM");
            this.fromName = config.fromName() == null ? "TruckGo" : config.fromName();
            this.http = http;
        }

        @Override public OutboundMessage.Channel channel() { return OutboundMessage.Channel.EMAIL; }
        @Override public String provider() { return "sendgrid"; }

        @Override public void send(OutboundMessage message) {
            Map<String, Object> body = Map.of(
                    "personalizations", List.of(Map.of("to", List.of(Map.of("email", message.destination())))),
                    "from", Map.of("email", from, "name", fromName),
                    "subject", message.subject() == null ? "TruckGo" : message.subject(),
                    "content", List.of(Map.of("type", "text/plain", "value", message.text())));
            try {
                http.post().uri("/v3/mail/send").header("Authorization", "Bearer " + apiKey).contentType(MediaType.APPLICATION_JSON)
                        .body(body).retrieve().toBodilessEntity();
            } catch (RestClientException ex) {
                throw new MessagingException("SendGrid request failed: " + ex.getClass().getSimpleName(), ex);
            }
        }
    }

    /** Resend e-mail API. */
    static final class Resend implements MessageGateway {
        private final RestClient http;
        private final String apiKey;
        private final String from;

        Resend(MessagingProperties.Email config, RestClient http) {
            this.apiKey = require(config.apiKey(), "EMAIL_API_KEY");
            String address = require(config.from(), "EMAIL_FROM");
            this.from = config.fromName() == null || config.fromName().isBlank() ? address : config.fromName() + " <" + address + ">";
            this.http = http;
        }

        @Override public OutboundMessage.Channel channel() { return OutboundMessage.Channel.EMAIL; }
        @Override public String provider() { return "resend"; }

        @Override public void send(OutboundMessage message) {
            Map<String, Object> body = Map.of("from", from, "to", List.of(message.destination()),
                    "subject", message.subject() == null ? "TruckGo" : message.subject(), "text", message.text());
            try {
                http.post().uri("/emails").header("Authorization", "Bearer " + apiKey).contentType(MediaType.APPLICATION_JSON)
                        .body(body).retrieve().toBodilessEntity();
            } catch (RestClientException ex) {
                throw new MessagingException("Resend request failed: " + ex.getClass().getSimpleName(), ex);
            }
        }
    }

    /**
     * eSMS.vn (SendMultipleMessage_V4_post_json). Phone numbers are sent in local form (0xxxxxxxxx). A response whose
     * CodeResult is not "100" is a failure.
     */
    static final class Esms implements MessageGateway {
        private final RestClient http;
        private final MessagingProperties.Sms config;

        Esms(MessagingProperties.Sms config, RestClient http) {
            require(config.apiKey(), "SMS_API_KEY");
            require(config.apiSecret(), "SMS_API_SECRET");
            this.config = config;
            this.http = http;
        }

        @Override public OutboundMessage.Channel channel() { return OutboundMessage.Channel.SMS; }
        @Override public String provider() { return "esms"; }

        static String localPhone(String e164) { return e164.startsWith("+84") ? "0" + e164.substring(3) : e164; }

        @Override public void send(OutboundMessage message) {
            java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("ApiKey", config.apiKey());
            body.put("SecretKey", config.apiSecret());
            body.put("Phone", localPhone(message.destination()));
            body.put("Content", message.text());
            body.put("SmsType", config.smsType() == null || config.smsType().isBlank() ? "2" : config.smsType());
            if (config.sender() != null && !config.sender().isBlank()) body.put("Brandname", config.sender());
            if (Boolean.TRUE.equals(config.sandbox())) body.put("Sandbox", "1");
            Map<?, ?> response;
            try {
                response = http.post().uri("/MainService.svc/json/SendMultipleMessage_V4_post_json/").contentType(MediaType.APPLICATION_JSON)
                        .body(body).retrieve().body(Map.class);
            } catch (RestClientException ex) {
                throw new MessagingException("eSMS request failed: " + ex.getClass().getSimpleName(), ex);
            }
            Object code = response == null ? null : response.get("CodeResult");
            if (code == null || !"100".equals(String.valueOf(code))) throw new MessagingException("eSMS rejected the message, CodeResult=" + code);
        }
    }

    /** Twilio Programmable Messaging. */
    static final class Twilio implements MessageGateway {
        private final RestClient http;
        private final String accountSid;
        private final String authorization;
        private final String from;

        Twilio(MessagingProperties.Sms config, RestClient http) {
            this.accountSid = require(config.apiKey(), "SMS_API_KEY (Twilio Account SID)");
            String token = require(config.apiSecret(), "SMS_API_SECRET (Twilio Auth Token)");
            this.from = require(config.sender(), "SMS_SENDER (Twilio phone number)");
            this.authorization = "Basic " + Base64.getEncoder().encodeToString((accountSid + ":" + token).getBytes(StandardCharsets.UTF_8));
            this.http = http;
        }

        @Override public OutboundMessage.Channel channel() { return OutboundMessage.Channel.SMS; }
        @Override public String provider() { return "twilio"; }

        @Override public void send(OutboundMessage message) {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("To", message.destination());
            form.add("From", from);
            form.add("Body", message.text());
            try {
                http.post().uri("/2010-04-01/Accounts/{sid}/Messages.json", accountSid).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().toBodilessEntity();
            } catch (RestClientException ex) {
                throw new MessagingException("Twilio request failed: " + ex.getClass().getSimpleName(), ex);
            }
        }
    }
}
