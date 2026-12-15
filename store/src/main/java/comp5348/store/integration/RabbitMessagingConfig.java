package comp5348.store.integration;

import comp5348.store.integration.delivery.RabbitDeliveryRequestPublisher;
import comp5348.store.integration.delivery.DeliveryStatusListener;
import comp5348.store.integration.notification.RabbitNotificationPublisher;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.Jackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.amqp.support.converter.SimpleMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class RabbitMessagingConfig {

    @Bean
    public Queue deliveryRequestsQueue() {
        return new Queue(RabbitDeliveryRequestPublisher.QUEUE, true);
    }

    @Bean
    public Queue deliveryStatusQueue() {
        return new Queue(DeliveryStatusListener.QUEUE, true);
    }

    @Bean
    public Queue emailNotificationsQueue() {
        return new Queue(RabbitNotificationPublisher.QUEUE, true);
    }

    @Bean
    @Primary
    public MessageConverter jsonMessageConverter() {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
        converter.setTypePrecedence(Jackson2JavaTypeMapper.TypePrecedence.INFERRED);
        return converter;
    }

    @Bean
    public MessageConverter rawDeliveryStatusMessageConverter() {
        return new SimpleMessageConverter();
    }
}
