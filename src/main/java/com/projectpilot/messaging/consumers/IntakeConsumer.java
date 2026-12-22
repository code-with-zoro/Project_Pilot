package com.projectpilot.messaging.consumers;

import com.projectpilot.config.rabbitmq.IntakeMessaging;
import com.projectpilot.repositories.OutboxRepository;
import java.util.UUID;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="pilot.messaging",havingValue="true")
public record IntakeConsumer(OutboxRepository repo) {
    @RabbitListener(queues=IntakeMessaging.QUEUE)
    public void consume(String id) {
        repo.deliver(UUID.fromString(id));
    }
}
