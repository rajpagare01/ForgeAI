package com.forgeai.identity.notification;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "forgeai.rabbitmq.enabled", havingValue = "true")
public class NotificationRabbitConfig {

    public static final String NOTIFICATION_DOMAIN_EVENTS_QUEUE = "forgeai.identity.notifications.events.queue";

    @Bean
    public FanoutExchange notificationFanoutExchange() {
        return new FanoutExchange(NotificationStreamService.NOTIFICATION_FANOUT_EXCHANGE, true, false);
    }

    @Bean
    public AnonymousQueue notificationFanoutReplicaQueue() {
        return new AnonymousQueue();
    }

    @Bean
    public Binding notificationFanoutBinding(
            @Qualifier("notificationFanoutExchange") FanoutExchange notificationFanoutExchange,
            @Qualifier("notificationFanoutReplicaQueue") AnonymousQueue replicaQueue) {
        return BindingBuilder.bind(replicaQueue).to(notificationFanoutExchange);
    }

    @Bean
    public Queue notificationDomainEventsQueue() {
        return QueueBuilder.durable(NOTIFICATION_DOMAIN_EVENTS_QUEUE).build();
    }

    @Bean
    public Binding notificationDomainEventsBinding(
            @Qualifier("forgeAiEventsExchange") TopicExchange forgeAiEventsExchange,
            @Qualifier("notificationDomainEventsQueue") Queue queue) {
        return BindingBuilder.bind(queue).to(forgeAiEventsExchange).with("#");
    }
}
