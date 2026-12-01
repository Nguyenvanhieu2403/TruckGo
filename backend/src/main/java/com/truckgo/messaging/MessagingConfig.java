package com.truckgo.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class MessagingConfig {
    private static final Logger log = LoggerFactory.getLogger(MessagingConfig.class);

    @Bean
    MessageGateway emailGateway(MessagingProperties properties, Environment environment) {
        MessagingProperties.Email config = properties.email();
        MessageGateway gateway = switch (config.providerName()) {
            case "log" -> new LogGateway(OutboundMessage.Channel.EMAIL);
            case "none" -> new DisabledGateway(OutboundMessage.Channel.EMAIL);
            case "sendgrid" -> new HttpGateways.SendGrid(config, HttpGateways.client("https://api.sendgrid.com"));
            case "resend" -> new HttpGateways.Resend(config, HttpGateways.client("https://api.resend.com"));
            default -> throw new IllegalStateException("Unknown app.messaging.email.provider: " + config.provider());
        };
        warnIfLogInProduction(gateway, environment);
        return gateway;
    }

    @Bean
    MessageGateway smsGateway(MessagingProperties properties, Environment environment) {
        MessagingProperties.Sms config = properties.sms();
        MessageGateway gateway = switch (config.providerName()) {
            case "log" -> new LogGateway(OutboundMessage.Channel.SMS);
            case "none" -> new DisabledGateway(OutboundMessage.Channel.SMS);
            case "esms" -> new HttpGateways.Esms(config, HttpGateways.client(baseUrl(config, "https://rest.esms.vn")));
            case "twilio" -> new HttpGateways.Twilio(config, HttpGateways.client(baseUrl(config, "https://api.twilio.com")));
            default -> throw new IllegalStateException("Unknown app.messaging.sms.provider: " + config.provider());
        };
        warnIfLogInProduction(gateway, environment);
        return gateway;
    }

    @Bean
    TaskExecutor messagingExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("messaging-");
        executor.initialize();
        return executor;
    }

    private static String baseUrl(MessagingProperties.Sms config, String fallback) {
        return config.baseUrl() == null || config.baseUrl().isBlank() ? fallback : config.baseUrl().trim();
    }

    private static void warnIfLogInProduction(MessageGateway gateway, Environment environment) {
        log.info("{} provider: {}", gateway.channel(), gateway.provider());
        if ("log".equals(gateway.provider()) && environment.acceptsProfiles(Profiles.of("prod")))
            log.warn("{} provider is 'log' in production: verification codes are written to the log instead of being sent. Configure a real provider.", gateway.channel());
    }
}
