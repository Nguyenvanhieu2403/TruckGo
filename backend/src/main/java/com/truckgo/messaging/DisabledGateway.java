package com.truckgo.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Provider {@code none}: the channel is switched off and messages are dropped. */
class DisabledGateway implements MessageGateway {
    private static final Logger log = LoggerFactory.getLogger(DisabledGateway.class);
    private final OutboundMessage.Channel channel;

    DisabledGateway(OutboundMessage.Channel channel) { this.channel = channel; }

    @Override public OutboundMessage.Channel channel() { return channel; }
    @Override public String provider() { return "none"; }
    @Override public boolean available() { return false; }

    @Override public void send(OutboundMessage message) {
        log.warn("{} channel is disabled; message to {} dropped", channel, message.maskedDestination());
    }
}
