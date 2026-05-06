package com.aimeeting.platform.modules.job.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(prefix = "job.queue", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JobQueueRabbitConfig {

    @Bean
    public DirectExchange jobExecuteExchange(JobQueueProperties properties) {
        return new DirectExchange(properties.getExecuteExchange(), true, false);
    }

    @Bean
    public Queue jobExecuteQueue(JobQueueProperties properties) {
        return new Queue(properties.getExecuteQueue(), true);
    }

    @Bean
    public Binding jobExecuteBinding(Queue jobExecuteQueue, DirectExchange jobExecuteExchange, JobQueueProperties properties) {
        return BindingBuilder.bind(jobExecuteQueue).to(jobExecuteExchange).with(properties.getExecuteRoutingKey());
    }

    @Bean
    public DirectExchange jobDlqExchange(JobQueueProperties properties) {
        return new DirectExchange(properties.getDlqExchange(), true, false);
    }

    @Bean
    public Queue jobDlqQueue(JobQueueProperties properties) {
        return new Queue(properties.getDlqQueue(), true);
    }

    @Bean
    public Binding jobDlqBinding(Queue jobDlqQueue, DirectExchange jobDlqExchange, JobQueueProperties properties) {
        return BindingBuilder.bind(jobDlqQueue).to(jobDlqExchange).with(properties.getDlqRoutingKey());
    }

    @Bean
    public MessageConverter rabbitMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter rabbitMessageConverter) {
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        rabbitTemplate.setMessageConverter(rabbitMessageConverter);
        return rabbitTemplate;
    }
}
