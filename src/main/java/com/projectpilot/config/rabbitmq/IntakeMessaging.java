package com.projectpilot.config.rabbitmq;

import org.springframework.amqp.core.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="pilot.messaging",havingValue="true")
public class IntakeMessaging {
    public static final String QUEUE = "pilot.intake";
    @Bean Queue intakeQueue() {
        return QueueBuilder.durable(QUEUE).deadLetterExchange("")
            .deadLetterRoutingKey(QUEUE+".dead").build();
    }
    @Bean Queue deadIntake() { return QueueBuilder.durable(QUEUE+".dead").build(); }
    @Bean Declarables analysisQueues() {
        var all=new java.util.ArrayList<Declarable>();
        for(String name:java.util.List.of("pilot.code.review.queue","pilot.documentation.ingestion.queue",
            "pilot.code.impact.queue","pilot.project.summary.queue")) {
            all.add(QueueBuilder.durable(name).deadLetterExchange("").deadLetterRoutingKey(name+".dead").build());
            all.add(QueueBuilder.durable(name+".dead").build());
        }
        return new Declarables(all);
    }
}
