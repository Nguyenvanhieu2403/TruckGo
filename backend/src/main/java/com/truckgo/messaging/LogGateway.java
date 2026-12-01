package com.truckgo.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development provider: writes the message to the log instead of sending it, so verification and password-reset codes
 * can be read locally (and by E2E tests) without an e-mail or SMS account. Never use it in production.
 */
class LogGateway implements MessageGateway {
    private static final Logger log = LoggerFactory.getLogger(LogGateway.class);
    private final OutboundMessage.Channel channel;

    LogGateway(OutboundMessage.Channel channel) { this.channel = channel; }

    @Override public OutboundMessage.Channel channel() { return channel; }
    @Override public String provider() { return "log"; }

    @Override public void send(OutboundMessage message) {
        log.info("[DEV {}] to={} subject={} text={}", channel, message.destination(), message.subject(), message.text());
    }
}
