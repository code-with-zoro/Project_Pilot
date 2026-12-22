package com.projectpilot.services.impact;

import com.fasterxml.jackson.databind.JsonNode;
import com.projectpilot.dtos.events.Intake.FileRow;
import com.projectpilot.dtos.request.Intelligence.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.*;
import java.util.*;
import org.springframework.stereotype.Service;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
public record DependencyService(GraphRepository graph, MemoryRepository memory) {
    private String checked(String value,int max) {
        if(value!=null && (value.isBlank() || value.length()>max)) throw new ApiException(BAD_REQUEST);
        return value;
    }

    private String symbol(JsonNode node) {
        if(node.isTextual()) return checked(node.asText(),512);
        return checked(node.path("symbolId").asText(node.path("symbol").asText(node.path("name").asText(null))),512);
    }

    public void index(UUID project,FileRow file,FileRow before,UUID event,JsonNode input,boolean same) {
        boolean renamed=before!=null && !before.path().equals(file.path());
        if(renamed) graph.rename(file.integrationId(),before.path(),file.path());
        if(before!=null && !Objects.equals(before.digest(),file.digest()))
            graph.invalidate(file.integrationId(),file.path());
        if(!same) memory.schedule(project);
        if(file.deleted()) {
            graph.replace(file,event,false,List.of(),List.of(),"DELETED");
            return;
        }
        if((same || renamed && Objects.equals(before.digest(),file.digest())) &&
                !input.has("references") && !input.has("changedSymbols")) return;
        if(input.path("changedSymbols").size()>256 || input.path("references").size()>500)
            throw new ApiException(BAD_REQUEST);
        String mode=input.path("inventoryMode").asText("DELTA");
        if(!Set.of("FULL","DELTA").contains(mode)) throw new ApiException(BAD_REQUEST);
        var symbols=new LinkedHashMap<String,Symbol>();
        var removed=new HashSet<String>();
        for(var s:input.path("changedSymbols")) {
            String id=symbol(s);
            if(id==null) throw new ApiException(BAD_REQUEST);
            String change=s.path("changeType").asText("MODIFIED");
            if(!Set.of("ADDED","REMOVED","MODIFIED","UNCHANGED").contains(change)) throw new ApiException(BAD_REQUEST);
            if(change.equals("REMOVED")) removed.add(id);
            symbols.put(id,new Symbol(id,checked(s.path("kind").textValue(),64),checked(s.path("signature").textValue(),1024),change));
        }
        var refs=new LinkedHashSet<Reference>();
        boolean complete="COMPLETE".equals(input.path("referenceCoverage").asText())
            && input.has("references") && !symbols.isEmpty();
        for(var r:input.path("references")) {
            String id=symbol(r);
            String path=checked(r.path("filePath").textValue(),1024);
            if(!r.isObject() || id==null || path==null) {
                complete=false;
                continue;
            }
            int start=r.path("startLine").asInt(),end=r.path("endLine").asInt(start);
            if(start<0 || end<start) throw new ApiException(BAD_REQUEST);
            if(start==0 || !symbols.containsKey(id)) complete=false;
            if(removed.contains(id)) continue;
            symbols.putIfAbsent(id,new Symbol(id,null,null,"MODIFIED"));
            refs.add(new Reference(id,path,checked(r.path("caller").textValue(),512),
                checked(r.path("referenceType").asText("REFERENCE"),64),start,end,
                checked(r.path("snippet").textValue(),2048),file.revision(),event));
        }
        if(mode.equals("DELTA")) {
            var touched=new HashSet<>(symbols.keySet());
            for(var old:graph.symbols(file.id())) if(!touched.contains(old.symbolId()) && !"REMOVED".equals(old.changeType()))
                symbols.put(old.symbolId(),new Symbol(old.symbolId(),old.kind(),old.signature(),"UNCHANGED"));
            for(var old:graph.references(file.id())) if(!touched.contains(old.symbolId())) refs.add(old);
        }
        if(refs.size()>2500 || symbols.size()>2000) throw new ApiException(BAD_REQUEST);
        // The extension can assert coverage but cannot independently verify its own inventory.
        graph.replace(file,event,false,symbols.values(),List.copyOf(refs),mode);
    }

    public Map<String,Object> dependencies(UUID owner,UUID fileId) {
        var file=graph.file(owner,fileId);
        return Map.of("file",file,"symbols",graph.symbols(fileId),"references",graph.references(fileId),
            "referencedPaths",graph.referencedPaths(file));
    }
}
