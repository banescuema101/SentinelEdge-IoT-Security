package com.sentineledge.alert_notification_service.config;

import com.sentineledge.alert_notification_service.service.AlertNotificationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.listener.adapter.MessageListenerAdapter;

// Marks this class as a Spring configuration class that defines beans at startup.
@Configuration
public class RedisAlertConfig {

    // It wraps the AlertNotificationListener so Redis knows which method to call
    // whenever a new message arrives on the subscribed channel.
    @Bean
    public MessageListenerAdapter listenerAdapter(AlertNotificationListener listener) {
        // calls listener.handleAlertMessage(String message) for every incoming message.
        return new MessageListenerAdapter(listener, "handleAlertMessage");
    }

    // Manages the background connection to Redis and listens for Pub / Sub messages
    @Bean
    public RedisMessageListenerContainer redisContainer(
            RedisConnectionFactory connectionFactory,
            MessageListenerAdapter listenerAdapter) {

        RedisMessageListenerContainer container = new RedisMessageListenerContainer();

        // Connect the container to our Redis server
        // connectionFactory is auto-cinfigured using spring.data.redis.* in application.yaml
        container.setConnectionFactory(connectionFactory);

        // subscribe to the "alerts-channel" topic and forward messages to my listener adapter.
        container.addMessageListener(listenerAdapter, new PatternTopic("alerts-channel"));
        return container;
    }
}