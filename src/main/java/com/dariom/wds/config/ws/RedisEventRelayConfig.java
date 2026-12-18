package com.dariom.wds.config.ws;

import static com.dariom.wds.websocket.RedisRoomEventPublisher.ROOM_EVENTS;

import com.dariom.wds.websocket.RedisRoomEventSubscriber;
import com.dariom.wds.websocket.model.EventPayload;
import com.dariom.wds.websocket.model.EventPayloadMixin;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class RedisEventRelayConfig {

  @Bean
  RedisMessageListenerContainer redisMessageListenerContainer(
      RedisConnectionFactory connectionFactory,
      RedisRoomEventSubscriber subscriber) {
    var container = new RedisMessageListenerContainer();
    container.setConnectionFactory(connectionFactory);
    container.addMessageListener(subscriber, new ChannelTopic(ROOM_EVENTS));

    return container;
  }

  // typed as JsonMapper so Boot uses it app-wide: STOMP messages need the payload type too
  @Bean
  JsonMapper redisEventObjectMapper(JsonMapper.Builder builder) {
    return builder.addMixIn(EventPayload.class, EventPayloadMixin.class).build();
  }
}
