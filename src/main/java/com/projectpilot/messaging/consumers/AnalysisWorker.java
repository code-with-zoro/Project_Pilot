package com.projectpilot.messaging.consumers;

import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.AnalysisRepository;
import com.projectpilot.repositories.AnalysisRepository.Kind;
import com.projectpilot.services.analysis.ReviewService;
import com.projectpilot.services.impact.ImpactService;
import com.projectpilot.repositories.MemoryRepository;
import com.projectpilot.services.documentation.DocumentationService;
import java.util.UUID;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="pilot.messaging",havingValue="true")
public record AnalysisWorker(AnalysisRepository jobs, ReviewService reviews,ImpactService impact,MemoryRepository memory,
                             DocumentationService documents, RabbitTemplate rabbit) {
    @Scheduled(fixedDelay=1500)
    public void dispatch() {
        for(Kind kind:Kind.values()) {
            String queue=switch(kind) {
                case REVIEW -> "pilot.code.review.queue";
                case DOCUMENT -> "pilot.documentation.ingestion.queue";
                case IMPACT -> "pilot.code.impact.queue";
                case SUMMARY -> "pilot.project.summary.queue";
            };
            for(UUID id:jobs.due(kind)) rabbit.convertAndSend(queue,id.toString());
        }
    }

    @RabbitListener(queues="pilot.code.review.queue")
    public void review(String id) { process(Kind.REVIEW,UUID.fromString(id)); }

    @RabbitListener(queues="pilot.documentation.ingestion.queue")
    public void ingest(String id) { process(Kind.DOCUMENT,UUID.fromString(id)); }

    @RabbitListener(queues="pilot.code.impact.queue")
    public void impactReport(String id) { process(Kind.IMPACT,UUID.fromString(id)); }

    @RabbitListener(queues="pilot.project.summary.queue")
    public void summary(String id) { process(Kind.SUMMARY,UUID.fromString(id)); }

    public void process(Kind kind,UUID id) {
        jobs.claim(kind,id).ifPresent(work -> {
            try(var guard=new com.projectpilot.services.ExecutionGuard(jobs,kind,work)) {
                switch(kind) {
                    case REVIEW -> reviews.run(work);
                    case DOCUMENT -> documents.index(work);
                    case IMPACT -> impact.analyze(work);
                    case SUMMARY -> memory.summarize(work);
                }
            } catch(Exception ex) {
                String code=ex instanceof ApiException api ? api.status.name() :
                    kind+"_FAILURE";
                jobs.fail(kind,work,code);
            }
        });
    }
}
