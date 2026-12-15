package comp5348.deliveryco.integration;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.Jackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.amqp.support.converter.SimpleMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class RabbitMessagingConfig {

    public static final String DELIVERY_REQUESTS = "delivery.requests";
    public static final String DELIVERY_STATUS = "delivery.status";

    @Bean
    public Queue deliveryRequestsQueue() {
        return new Queue(DELIVERY_REQUESTS, true);
    }

    @Bean
    public Queue deliveryStatusQueue() {
        return new Queue(DELIVERY_STATUS, true);
    }

    @Bean
    @Primary
    public MessageConverter jsonMessageConverter() {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
        converter.setTypePrecedence(Jackson2JavaTypeMapper.TypePrecedence.INFERRED);
        return converter;
    }

    @Bean
    public MessageConverter rawDeliveryRequestMessageConverter() {
        return new SimpleMessageConverter();
    }
}
