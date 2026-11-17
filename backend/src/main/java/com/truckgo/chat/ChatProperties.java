package com.truckgo.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** app.chat.*: how long a completed order stays writable, and a per-user send limit. */
@ConfigurationProperties("app.chat")
public record ChatProperties(Duration openAfterCompletion, int maxMessagesPerMinute) {
    public ChatProperties {
        if (openAfterCompletion == null) openAfterCompletion = Duration.ofDays(7);
        if (maxMessagesPerMinute <= 0) maxMessagesPerMinute = 20;
    }
}
