package com.truckgo.messaging;

/**
 * One message to deliver after the surrounding transaction commits. {@code destination} is an e-mail address or an
 * E.164 phone number depending on {@code channel}. {@code sensitive} marks texts holding a one-time code: they are never
 * written to the log outside the {@code log} provider.
 */
public record OutboundMessage(Channel channel, String destination, String subject, String text, boolean sensitive) {
    public enum Channel { EMAIL, SMS }

    public static OutboundMessage email(String to, String subject, String text, boolean sensitive) { return new OutboundMessage(Channel.EMAIL, to, subject, text, sensitive); }
    public static OutboundMessage sms(String phone, String text, boolean sensitive) { return new OutboundMessage(Channel.SMS, phone, null, text, sensitive); }

    /** Masks the destination for logs: n***@domain.vn, +8490****567. */
    public String maskedDestination() { return mask(destination); }

    public static String mask(String value) {
        if (value == null) return "";
        int at = value.indexOf('@');
        if (at > 0) return value.charAt(0) + "***" + value.substring(at);
        if (value.length() <= 6) return "***";
        return value.substring(0, 5) + "****" + value.substring(value.length() - 3);
    }
}
