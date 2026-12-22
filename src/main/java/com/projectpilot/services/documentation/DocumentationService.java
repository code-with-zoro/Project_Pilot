package com.projectpilot.services.documentation;

import com.projectpilot.dtos.request.Analysis.*;
import com.projectpilot.entities.AiProviderConfigEntity;
import com.projectpilot.enums.Purpose;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.integration.documentation.*;
import com.projectpilot.integration.providers.ProviderGateway;
import com.projectpilot.repositories.DocumentRepository;
import com.projectpilot.services.*;
import com.projectpilot.validators.EventValidator;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Service
public class DocumentationService {
    private final DocumentRepository docs;
    private final ProjectService projects;
    private final ProviderService providers;
    private final ProviderGateway gateway;
    private final DocumentReader reader;
    private final DocumentationHttp web;

    public DocumentationService(DocumentRepository docs, ProjectService projects, ProviderService providers,
                                ProviderGateway gateway, DocumentReader reader, DocumentationHttp web) {
        this.docs=docs;
        this.projects=projects;
        this.providers=providers;
        this.gateway=gateway;
        this.reader=reader;
        this.web=web;
    }

    private String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private String key(AiProviderConfigEntity config) {
        return hash(config.id+"|"+config.baseUrl+"|"+config.model);
    }

    public Document upload(UUID owner, UUID project, String name, byte[] bytes, String framework, String version) {
        return upload(owner,project,name,bytes,framework,version,null);
    }

    public Document upload(UUID owner, UUID project, String name, byte[] bytes, String framework, String version,String language) {
        return upload(owner,project,name,bytes,framework,version,language,Priority.NORMAL);
    }

    @Transactional
    public Document upload(UUID owner,UUID project,String name,byte[] bytes,String framework,String version,String language,Priority priority) {
        if(language!=null && language.length()>60) throw new ApiException(BAD_REQUEST);
        projects.get(owner,project);
        if(name==null || name.length()>255 || !name.matches("(?i)[^/\\\\]+[.](pdf|txt|docx|md|markdown|html|htm)")
            || bytes.length==0 || bytes.length>5242880 || framework!=null && framework.length()>100 ||
            version!=null && version.length()>80) throw new ApiException(BAD_REQUEST);
        com.projectpilot.validators.Guardrails.document(name);
        for(String value:new String[]{name,framework,version,language}) if(value!=null) EventValidator.safe(value);
        try { reader.read(name,bytes); }
        catch(ApiException denied) { throw denied; }
        catch(Exception invalid) { throw new ApiException(BAD_REQUEST); }
        String payload=Base64.getEncoder().encodeToString(bytes);
        return docs.add(owner,project,name,null,framework,version,hash(payload+"|"+framework+"|"+version+"|"+language),payload,language,priority);
    }

    @Transactional
    public List<Document> pages(UUID owner, UUID project, Pages pages) {
        projects.get(owner,project);
        docs.allowUrl(project);
        return pages.urls().stream().distinct().map(url -> {
            for(String value:new String[]{url,pages.framework(),pages.version(),pages.language()})
                if(value!=null) EventValidator.safe(value);
            var uri=web.check(url);
            String name=uri.getHost()+uri.getPath();
            return docs.add(owner,project,name.substring(0,Math.min(255,name.length())),url,
                pages.framework(),pages.version(),hash(url+"|"+pages.framework()+"|"+pages.version()+"|"+pages.language()),null,pages.language(),pages.priority());
        }).toList();
    }

    public List<Document> list(UUID owner, UUID project) {
        projects.get(owner,project);
        return docs.list(owner,project);
    }

    public void index(Work work) throws Exception {
        var doc=docs.get(work.owner(),work.id());
        if(doc.url()!=null) docs.allowUrl(work.project());
        var page=doc.url()==null ? new DocumentationHttp.Page(doc.name(),Base64.getDecoder().decode(docs.payload(doc.id())))
                                 : web.fetch(doc.url());
        var sections=reader.read(page.name(),page.data());
        var chunks=new ArrayList<Chunk>();
        var key=key(providers.selected(work.owner(),work.project(),Purpose.EMBEDDING));
        for(var section:sections) {
            var config=providers.selected(work.owner(),work.project(),Purpose.EMBEDDING);
            if(!key.equals(key(config)) || docs.get(work.owner(),work.id()).generation()!=doc.generation())
                throw new ApiException(CONFLICT);
            float[] vector=gateway.embed(config.operation("INDEX"),section.body());
            if(!chunks.isEmpty() && chunks.getFirst().vector().length!=vector.length) throw new ApiException(BAD_GATEWAY);
            chunks.add(new Chunk(section.label(),section.body(),vector));
        }
        docs.index(work,doc,chunks,hash(Base64.getEncoder().encodeToString(page.data())),key);
    }

    public List<Citation> retrieve(Work work,String input) {
        AiProviderConfigEntity config;
        try { config=providers.selected(work.owner(),work.project(),Purpose.EMBEDDING); }
        catch(ApiException ex) {
            if(ex.status==CONFLICT) return List.of();
            throw ex;
        }
        String key=key(config);
        if(!docs.available(work.project(),key)) return List.of();
        String lower=input.toLowerCase(Locale.ROOT);
        String language=lower.contains(".java")?"java":lower.contains(".py")?"python":lower.contains(".ts")?"typescript":"";
        String framework=lower.contains("org.springframework") || lower.contains("spring boot") ? "spring boot":"";
        var pattern=java.util.regex.Pattern.compile("spring[- ]boot[ :@v-]+([0-9]+[.][0-9]+(?:[.][0-9]+)?)").matcher(lower);
        String version=pattern.find()?pattern.group(1):"";
        String hints=input.lines().filter(l->l.startsWith("import ") || l.startsWith("@")).limit(12)
            .collect(java.util.stream.Collectors.joining("\n"));
        String query=language+" "+framework+" "+version+" "+hints.substring(0,Math.min(1000,hints.length()))+"\n"+input;
        return docs.search(work.project(),key,gateway.embed(config.operation("RETRIEVAL"),query.substring(0,Math.min(4000,query.length()))),
            language,framework,version);
    }
}
