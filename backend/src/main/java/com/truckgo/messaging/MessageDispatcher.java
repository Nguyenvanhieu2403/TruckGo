package com.truckgo.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.RejectedExecutionException;

/**
 * Queues e-mail/SMS to be sent after the current transaction commits, on a small background pool, so a slow or failing
 * provider never holds a database transaction or fails the user's request. Each message is tried twice.
 */
@Component
public class MessageDispatcher {
    private static final Logger log = LoggerFactory.getLogger(MessageDispatcher.class);
    private final ApplicationEventPublisher events;
    private final MessageGateway email;
    private final MessageGateway sms;
    private final ThreadPoolTaskExecutor executor;

    public MessageDispatcher(ApplicationEventPublisher events, @Qualifier("emailGateway") MessageGateway email,
                             @Qualifier("smsGateway") MessageGateway sms) {
        this.events = events;
        this.email = email;
        this.sms = sms;
        // Private pool (not a bean, so Spring Boot's default task executor stays in place for everything else).
        ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(2);
        pool.setMaxPoolSize(4);
        pool.setQueueCapacity(1000);
        pool.setThreadNamePrefix("messaging-");
        pool.setWaitForTasksToCompleteOnShutdown(true);
        pool.setAwaitTerminationSeconds(10);
        pool.initialize();
        this.executor = pool;
    }

    @jakarta.annotation.PreDestroy
    void shutdown() { executor.shutdown(); }

    /** Must be called inside a transaction; the message is dropped if it rolls back. */
    public void sendAfterCommit(OutboundMessage message) { events.publishEvent(new Queued(message)); }

    public boolean available(OutboundMessage.Channel channel) { return gateway(channel).available(); }

    record Queued(OutboundMessage message) { }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void onCommitted(Queued queued) {
        try {
            executor.execute(() -> deliver(queued.message()));
        } catch (RejectedExecutionException ex) {
            log.error("Messaging queue full; {} to {} dropped", queued.message().channel(), queued.message().maskedDestination());
        }
    }

    void deliver(OutboundMessage message) {
        MessageGateway gateway = gateway(message.channel());
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                gateway.send(message);
                return;
            } catch (RuntimeException ex) {
                log.warn("{} via {} to {} failed (attempt {}): {}", message.channel(), gateway.provider(), message.maskedDestination(), attempt, ex.getMessage());
            }
        }
    }

    private MessageGateway gateway(OutboundMessage.Channel channel) { return channel == OutboundMessage.Channel.EMAIL ? email : sms; }
}
