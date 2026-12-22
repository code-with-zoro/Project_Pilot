package com.projectpilot.services.impact;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.projectpilot.dtos.request.Analysis.Work;
import com.projectpilot.dtos.request.Intelligence.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.*;
import com.projectpilot.services.documentation.DocumentationService;
import com.projectpilot.validators.EventValidator;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class ImpactService {
    private final GraphRepository graph;
    private final MemoryRepository memory;
    private final ObjectMapper json;
    private final DocumentationService documents;

    private final RiskEngine engine;

    public ImpactService(GraphRepository graph,MemoryRepository memory,ObjectMapper json,DocumentationService documents,RiskEngine engine) {
        this.engine=engine;
        this.graph=graph;
        this.memory=memory;
        this.json=json;
        this.documents=documents;
    }

    private record Step(FileInfo file,String symbol,int depth,List<String> path,String origin) {}

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Report request(UUID owner,UUID project,Impact input) {
        var root=graph.file(owner,input.fileId());
        if(!project.equals(root.projectId())) throw new ApiException(NOT_FOUND);
        var versions=graph.versions(root.id());
        if(versions.isEmpty()) throw new ApiException(CONFLICT);
        int depth=input.maxDepth()==null ? 3 : input.maxDepth();
        ObjectNode evidence=trace(root,depth,input.maxEdges()==null?100:input.maxEdges());
        evidence.put("aiReasoning",input.aiReasoning());
        Version current=versions.getFirst();
        graph.completedReview(root.id(),current.eventId()).ifPresent(id->evidence.put("reviewId",id.toString()));
        Version previous=versions.size()>1 ? versions.get(1) : null;
        evidence.put("filePath",root.path()).put("requestedRevision",root.revision())
            .put("snapshotRevision",current.revision()).put("deleted",root.deleted());
        if(previous!=null) evidence.put("previousRevision",previous.revision()).put("previousPath",previous.path());
        else {
            evidence.put("partial",true);
            evidence.withArray("limitations").add("No prior snapshot");
        }
        String old=previous==null ? "" : Objects.toString(previous.sourceText(),"");
        String next=Objects.toString(current.sourceText(),"");
        evidence.set("structure",json.valueToTree(new JavaAnalyzer().compare(root.path(),old,next)));
        var change=change(old,next);
        evidence.set("change",change);
        if(change.get("truncated").asBoolean()) {
            evidence.put("partial",true);
            evidence.withArray("limitations").add("Change excerpt truncated");
        }
        evidence.set("knowledge",json.valueToTree(memory.knowledge(project)));
        evidence.set("previousReviews",json.valueToTree(memory.reviews(project,root.id())));
        UUID id=graph.store(project,root.id(),current.eventId(),evidence);
        return graph.report(owner,id);
    }

    private ObjectNode change(String old,String next) {
        var a=old.lines().toList();
        var b=next.lines().toList();
        int prefix=0,suffix=0,limit=Math.min(a.size(),b.size());
        while(prefix<limit && a.get(prefix).equals(b.get(prefix))) prefix++;
        while(suffix<limit-prefix && a.get(a.size()-1-suffix).equals(b.get(b.size()-1-suffix))) suffix++;
        String before=String.join("\n",a.subList(prefix,a.size()-suffix));
        String after=String.join("\n",b.subList(prefix,b.size()-suffix));
        return json.createObjectNode().put("contentChanged",!old.equals(next))
            .put("firstChangedLine",prefix+1).put("previousSpanLines",a.size()-prefix-suffix)
            .put("currentSpanLines",b.size()-prefix-suffix).put("before",before.substring(0,Math.min(before.length(),3000)))
            .put("after",after.substring(0,Math.min(after.length(),3000)))
            .put("truncated",before.length()>3000 || after.length()>3000);
    }

    private ObjectNode trace(FileInfo root,int depth,int maxEdges) {
        var evidence=json.createObjectNode().put("maxDepth",depth);
        evidence.set("symbols",json.valueToTree(graph.symbols(root.id())));
        evidence.set("historicalDependents",json.valueToTree(graph.priorPaths(root.id())));
        var edges=evidence.putArray("references");
        var gaps=new LinkedHashSet<String>();
        var queue=new ArrayDeque<Step>();
        var visited=new HashSet<List<String>>();
        var direct=new LinkedHashSet<String>();
        var indirect=new LinkedHashSet<String>();
        var affected=new HashSet<String>();
        graph.symbols(root.id()).stream().filter(s->!"UNCHANGED".equals(s.changeType()))
            .forEach(s->affected.add(s.symbolId()));
        queue.add(new Step(root,null,0,List.of(root.path()),""));
        while(!queue.isEmpty()) {
            Step step=queue.remove();
            if(!visited.add(List.of(step.file().id().toString(),Objects.toString(step.symbol(),""),step.origin()))) continue;
            if(!step.file().complete()) gaps.add("Missing or partial reference coverage");
            var refs=graph.references(step.file().id());
            if(step.symbol()!=null && graph.symbols(step.file().id()).stream()
                    .noneMatch(s->s.symbolId().equals(step.symbol()))) gaps.add("Caller symbol not indexed");
            for(var ref:refs) {
                if(step.depth()==0 && !affected.contains(ref.symbolId())) continue;
                if(step.symbol()!=null && !step.symbol().equals(ref.symbolId())) continue;
                if(step.depth()>=depth) { gaps.add("Depth limit reached"); break; }
                if(edges.size()>=maxEdges) { gaps.add("Reference limit reached"); queue.clear(); break; }
                if(step.path().contains(ref.dependentPath())) { gaps.add("Cycle detected"); continue; }
                ObjectNode edge=json.valueToTree(ref);
                String origin=step.depth()==0?ref.symbolId():step.origin();
                edge.put("from",step.file().path()).put("depth",step.depth()+1).put("originSymbol",origin);
                var path=new ArrayList<>(step.path());
                path.add(ref.dependentPath());
                edge.set("path",json.valueToTree(path));
                edge.put("relationship","EXTENSION_REPORTED");
                edges.add(edge);
                (step.depth()==0 ? direct : indirect).add(ref.dependentPath());
                var target=graph.dependent(root.integrationId(),ref.dependentPath());
                if(target.isEmpty()) { gaps.add("Referenced file not synchronized"); continue; }
                if(ref.caller()==null) { gaps.add("Stopped at file-level evidence without caller identity"); continue; }
                queue.add(new Step(target.get(),ref.caller(),step.depth()+1,path,origin));
            }
        }
        indirect.removeAll(direct);
        evidence.set("directFiles",json.valueToTree(direct));
        evidence.set("indirectFiles",json.valueToTree(indirect));
        evidence.set("limitations",json.valueToTree(gaps));
        evidence.put("partial",!gaps.isEmpty());
        return evidence;
    }

    public void analyze(Work work) {
        var report=graph.report(work.owner(),work.id());
        var evidence=report.evidence();
        var result=json.createObjectNode();
        result.putArray("verifiedFailures");
        var risks=result.putArray("potentialImpacts");
        var tests=new LinkedHashSet<String>();
        String code=(evidence.at("/change/before").asText()+" "+evidence.at("/change/after").asText())
            .toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
        String path=evidence.path("filePath").asText();
        if(evidence.path("deleted").asBoolean()) {
            risks.add("Deleted file may leave unresolved references");
            for(var previous:evidence.path("historicalDependents"))
                tests.add("Recheck former dependent "+previous.asText()+" for references to the removed file");
        }
        if(evidence.path("change").path("contentChanged").asBoolean()) {
            risks.add("Changed implementation may alter return values or caller assumptions");
            tests.add("Compare previous and current behavior of "+path+" for valid, empty and invalid inputs");
        }
        if(code.matches(".*(public |interface |mapping|endpoint|controller|route|export |def |function ).*")) {
            risks.add("Public signature or API compatibility may change");
            tests.add("Verify caller compilation and request and response contracts");
        }
        if(code.matches(".*(throw|catch|null|exception|error).*")) {
            risks.add("Exception propagation or null handling may change");
            tests.add("Exercise exceptional and missing-value paths");
        }
        if(code.matches(".*(transaction|repository|entity|query|insert |update |delete |select ).*")) {
            risks.add("Database writes or transaction boundaries may differ");
            tests.add("Verify persisted state on commit and rollback");
        }
        if(code.matches(".*(auth|security|permission|token|role|principal).*")) {
            risks.add("Access decisions may change");
            tests.add("Check allowed and denied access for affected roles");
        }
        var dependentTests=new LinkedHashSet<String>();
        for(var edge:evidence.path("references")) {
            String target=edge.path("dependentPath").asText();
            if(target.toLowerCase(Locale.ROOT).matches(".*(test|spec).*") ||
                edge.path("referenceType").asText().equalsIgnoreCase("TEST")) dependentTests.add(target);
            tests.add("Exercise "+target+" at "+edge.path("symbolId").asText());
        }
        result.set("dependentTests",json.valueToTree(dependentTests));
        result.set("recommendedTests",json.valueToTree(tests));
        result.put("method","Reference traversal and change heuristics. No tests executed.");
        try {
            String query=path+" "+evidence.path("change").path("after").asText();
            EventValidator.safe(query);
            result.set("relatedDocumentation",json.valueToTree(documents.retrieve(work,query)));
        } catch(ApiException ex) {
            result.put("documentationUnavailable",true);
        }
        engine.evaluate(work,report,result);
        graph.complete(work,result);
    }
}
