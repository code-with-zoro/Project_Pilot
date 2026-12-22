package com.projectpilot.messaging.producers;

import com.projectpilot.config.rabbitmq.IntakeMessaging;
import com.projectpilot.repositories.OutboxRepository;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="pilot.messaging",havingValue="true")
public record IntakePublisher(OutboxRepository repo, RabbitTemplate rabbit) {
    @Scheduled(fixedDelay=1000)
    public void publish() {
        // Only the consumer marks delivery. A lost publish becomes eligible again after the lease.
        for (var id : repo.claim()) {
            try {
                rabbit.convertAndSend(IntakeMessaging.QUEUE,id.toString());
            } catch (AmqpException ex) {
                org.slf4j.LoggerFactory.getLogger(IntakePublisher.class)
                    .warn("Broker unavailable, intake delivery will retry");
                return;
            }
        }
    }
}
