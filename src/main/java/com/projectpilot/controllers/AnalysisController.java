package com.projectpilot.controllers;

import com.projectpilot.dtos.request.Analysis.*;
import com.projectpilot.repositories.*;
import com.projectpilot.services.ProjectService;
import com.projectpilot.services.analysis.ReviewService;
import com.projectpilot.services.documentation.DocumentationService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name="bearer")
public record AnalysisController(AnalysisRepository jobs, ReviewService reviews, ProjectService projects,
                                 DocumentationService documents, DocumentRepository docs) {
    private UUID owner(Principal p) { return UUID.fromString(p.getName()); }

    @PostMapping("/projects/{id}/reviews")
    @ResponseStatus(ACCEPTED)
    public Review request(Principal p,@PathVariable UUID id,@Valid @RequestBody Request input) {
        return reviews.get(owner(p),jobs.request(owner(p),id,input));
    }

    @GetMapping("/projects/{id}/reviews")
    public List<Review> reviews(Principal p,@PathVariable UUID id) { return reviews.list(owner(p),id); }

    @GetMapping("/projects/{id}/reviews/progress")
    public java.util.Map<String,Long> progress(Principal p,@PathVariable UUID id) {
        projects.get(owner(p),id);
        return jobs.progress(owner(p),id);
    }

    @GetMapping("/reviews/{id}")
    public Review review(Principal p,@PathVariable UUID id) { return reviews.get(owner(p),id); }

    @GetMapping("/reviews/{id}/findings")
    public com.fasterxml.jackson.databind.JsonNode findings(Principal p,@PathVariable UUID id) {
        var result=reviews.get(owner(p),id).result();
        return result==null ? com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode() : result.get("findings");
    }

    @PostMapping("/reviews/{id}/retry")
    @ResponseStatus(ACCEPTED)
    public Review retry(Principal p,@PathVariable UUID id) { return reviews.retry(owner(p),id); }

    @PostMapping(value="/projects/{id}/documents/upload",consumes="multipart/form-data")
    @ResponseStatus(ACCEPTED)
    public Document upload(Principal p,@PathVariable UUID id,@RequestPart MultipartFile file,
            @RequestParam(required=false) String framework,@RequestParam(required=false) String version,@RequestParam(required=false) String language,@RequestParam(defaultValue="NORMAL") Priority priority)
            throws java.io.IOException {
        return documents.upload(owner(p),id,file.getOriginalFilename(),file.getBytes(),framework,version,language,priority);
    }

    @PostMapping("/projects/{id}/documents/url")
    @ResponseStatus(ACCEPTED)
    public List<Document> pages(Principal p,@PathVariable UUID id,@Valid @RequestBody Pages input) {
        return documents.pages(owner(p),id,input);
    }

    @GetMapping("/projects/{id}/documents")
    public List<Document> documents(Principal p,@PathVariable UUID id) { return documents.list(owner(p),id); }

    @PutMapping("/documents/{id}/priority")
    public Document updatePriority(Principal p,@PathVariable UUID id,@Valid @RequestBody PriorityChange body) {
        return docs.priority(owner(p),id,body.priority());
    }

    @PostMapping("/projects/{id}/documents/preview")
    public List<Citation> preview(Principal p,@PathVariable UUID id,@Valid @RequestBody Preview body) {
        projects.get(owner(p),id);
        com.projectpilot.validators.EventValidator.safe(body.query());
        return documents.retrieve(new Work(UUID.randomUUID(),owner(p),id,null),body.query());
    }

    @GetMapping("/documents/{id}/status")
    public Document status(Principal p,@PathVariable UUID id) { return docs.get(owner(p),id); }

    @PostMapping("/documents/{id}/reindex")
    @ResponseStatus(ACCEPTED)
    public Document reindex(Principal p,@PathVariable UUID id) { return docs.reindex(owner(p),id); }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(Principal p,@PathVariable UUID id) { docs.delete(owner(p),id); }

    @GetMapping(value="/projects/{id}/events/stream",produces="text/event-stream")
    public SseEmitter stream(Principal p,@PathVariable UUID id,
            @RequestHeader(value="Last-Event-ID",defaultValue="0") long after) {
        UUID owner=owner(p);
        projects.get(owner,id);
        var emitter=new SseEmitter(60000L);
        var closed=new AtomicBoolean();
        emitter.onCompletion(()->closed.set(true));
        emitter.onTimeout(()->closed.set(true));
        Thread.startVirtualThread(()->{
            long cursor=after;
            try {
                for(int i=0;i<55 && !closed.get();i++) {
                    if(i%15==0) emitter.send(SseEmitter.event().comment("connected"));
                    for(Event event:jobs.feed(id,owner,cursor)) {
                        emitter.send(SseEmitter.event().id(Long.toString(event.seq())).name(event.kind()).data(event));
                        cursor=event.seq();
                    }
                    Thread.sleep(1000);
                }
                emitter.complete();
            } catch(Exception ex) { emitter.completeWithError(ex); }
        });
        return emitter;
    }
}
