package com.forgeai.testing.infrastructure.messaging;

import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.FanoutExchange;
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
    public static final String TESTING_IDENTITY_QUEUE = "forgeai.testing.identity.queue";
    public static final String TEST_RUN_FANOUT_EXCHANGE = "forgeai.testing.run.events.fanout";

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
    public Queue testingIdentityQueue() {
        return QueueBuilder.durable(TESTING_IDENTITY_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_NAME)
                .withArgument("x-dead-letter-routing-key", "dlq.testing.identity")
                .build();
    }

    @Bean
    public Binding bindTestingIdentityQueue(Queue testingIdentityQueue, TopicExchange forgeAiEventsExchange) {
        return BindingBuilder.bind(testingIdentityQueue).to(forgeAiEventsExchange).with("forgeai.identity.#");
    }

    @Bean
    public FanoutExchange testRunEventsFanoutExchange() {
        return ExchangeBuilder.fanoutExchange(TEST_RUN_FANOUT_EXCHANGE).durable(true).build();
    }

    @Bean
    public Queue testRunReplicaQueue() {
        return new AnonymousQueue();
    }

    @Bean
    public Binding bindTestRunReplicaQueue(
            Queue testRunReplicaQueue,
            FanoutExchange testRunEventsFanoutExchange) {
        return BindingBuilder.bind(testRunReplicaQueue).to(testRunEventsFanoutExchange);
    }
}

