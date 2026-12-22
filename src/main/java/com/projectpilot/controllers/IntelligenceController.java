package com.projectpilot.controllers;

import com.projectpilot.dtos.request.Intelligence.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.GraphRepository;
import com.projectpilot.services.impact.*;
import com.projectpilot.services.memory.ConversationService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.io.*;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name="bearer")
public record IntelligenceController(DependencyService dependencies,ImpactService impact,
                                     GraphRepository graph,ConversationService conversations) {
    @PutMapping("/reviews/{id}/findings/{finding}/resolution")
    @ResponseStatus(NO_CONTENT)
    public void resolve(Principal user,@PathVariable UUID id,@PathVariable UUID finding,@RequestParam boolean resolved) {
        conversations.resolve(owner(user),id,finding,resolved);
    }

    private UUID owner(Principal user) { return UUID.fromString(user.getName()); }

    @GetMapping("/projects/{id}/file-links")
    public List<GraphRepository.FileLink> fileLinks(Principal user,@PathVariable UUID id) {
        return graph.fileLinks(owner(user),id);
    }

    @GetMapping("/files/{id}/dependencies")
    public Map<String,Object> dependencies(Principal user,@PathVariable UUID id) {
        return dependencies.dependencies(owner(user),id);
    }

    @PostMapping("/projects/{id}/impact-analysis")
    @ResponseStatus(ACCEPTED)
    public Report impact(Principal user,@PathVariable UUID id,@Valid @RequestBody Impact input) {
        return impact.request(owner(user),id,input);
    }

    @GetMapping("/impact-analysis/{id}")
    public Report report(Principal user,@PathVariable UUID id) { return graph.report(owner(user),id); }

    @GetMapping("/projects/{id}/memory")
    public Knowledge knowledge(Principal user,@PathVariable UUID id) { return conversations.knowledge(owner(user),id); }

    @PutMapping("/projects/{id}/memory")
    public Knowledge update(Principal user,@PathVariable UUID id,@Valid @RequestBody Decisions input) {
        return conversations.decisions(owner(user),id,input);
    }

    @PostMapping("/projects/{id}/conversations")
    @ResponseStatus(CREATED)
    public Conversation create(Principal user,@PathVariable UUID id,@Valid @RequestBody CreateChat input) {
        return conversations.create(owner(user),id,input);
    }

    @GetMapping("/projects/{id}/conversations")
    public List<Conversation> list(Principal user,@PathVariable UUID id) { return conversations.list(owner(user),id); }

    @GetMapping("/conversations/{id}/messages")
    public List<ChatLine> history(Principal user,@PathVariable UUID id,@RequestParam(defaultValue="0") long after) {
        return conversations.messages(owner(user),id,after);
    }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(Principal user,@PathVariable UUID id) { conversations.delete(owner(user),id); }

    @PostMapping("/conversations/{id}/messages")
    public Map<String,String> ask(Principal user,@PathVariable UUID id,@Valid @RequestBody Ask input) {
        return Map.of("answer",conversations.answer(owner(user),id,input,null));
    }

    @PostMapping(value="/conversations/{id}/stream",produces="text/event-stream")
    public SseEmitter stream(Principal user,@PathVariable UUID id,@Valid @RequestBody Ask input) {
        UUID owner=owner(user);
        conversations.requireOwner(owner,id);
        var emitter=new SseEmitter(300000L);
        Thread.startVirtualThread(()->{
            try {
                conversations.answer(owner,id,input,text->{
                    try { emitter.send(SseEmitter.event().name("delta").data(Map.of("text",text))); }
                    catch(IOException ex) { throw new UncheckedIOException(ex); }
                });
                emitter.send(SseEmitter.event().name("done").data(Map.of("saved",true)));
                emitter.complete();
            } catch(Exception ex) {
                try {
                    String reason=ex instanceof ApiException e ? e.status.name() : "STREAM_FAILED";
                    emitter.send(SseEmitter.event().name("error").data(Map.of("reason",reason)));
                    emitter.complete();
                } catch(Exception disconnected) { emitter.completeWithError(disconnected); }
            }
        });
        return emitter;
    }
}
