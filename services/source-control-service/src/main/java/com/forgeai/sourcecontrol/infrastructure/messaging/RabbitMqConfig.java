package com.forgeai.sourcecontrol.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "forgeai.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
public class RabbitMqConfig {

    public static final String EXCHANGE_NAME = "forgeai.events.exchange";
    public static final String DLX_NAME = "forgeai.events.dlx";
    public static final String DLQ_NAME = "forgeai.events.dlq";
    public static final String SCM_IDENTITY_QUEUE = "forgeai.sourcecontrol.identity.queue";

    @Bean
    public TopicExchange forgeAiEventsExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE_NAME).durable(true).build();
    }

    @Bean
    public TopicExchange forgeAiDeadLetterExchange() {
        return ExchangeBuilder.topicExchange(DLX_NAME).durable(true).build();
    }

    @Bean
    public Queue forgeAiDeadLetterQueue() {
        return QueueBuilder.durable(DLQ_NAME).build();
    }

    @Bean
    public Binding bindDeadLetterQueue(Queue forgeAiDeadLetterQueue, TopicExchange forgeAiDeadLetterExchange) {
        return BindingBuilder.bind(forgeAiDeadLetterQueue).to(forgeAiDeadLetterExchange).with("#");
    }

    @Bean
    public Queue scmIdentityQueue() {
        return QueueBuilder.durable(SCM_IDENTITY_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_NAME)
                .withArgument("x-dead-letter-routing-key", "dlq.sourcecontrol.identity")
                .build();
    }

    @Bean
    public Binding bindScmIdentityQueue(Queue scmIdentityQueue, TopicExchange forgeAiEventsExchange) {
        return BindingBuilder.bind(scmIdentityQueue).to(forgeAiEventsExchange).with("forgeai.identity.#");
    }
}

