package com.truckgo.messaging;

/** Sends one message on one channel. Implementations throw {@link MessagingException} on failure. */
public interface MessageGateway {
    OutboundMessage.Channel channel();

    String provider();

    /** False for {@code none}: callers can tell the user the channel is not available instead of pretending it worked. */
    default boolean available() { return true; }

    void send(OutboundMessage message);
}
