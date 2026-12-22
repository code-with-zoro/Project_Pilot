package com.projectpilot.services;

import com.projectpilot.dtos.events.Intake.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
public class IntegrationService {
    private final IntakeRepository repo;
    private final ProjectService projects;
    private final String url;
    private final com.projectpilot.config.redis.IntakeLimit limit;
    private final SecureRandom random = new SecureRandom();

    public IntegrationService(IntakeRepository repo, ProjectService projects, com.projectpilot.config.redis.IntakeLimit limit,
            @Value("${server.port}") int port, @Value("${pilot.webhook-path}") String path) {
        this.repo = repo;
        this.limit = limit;
        this.projects = projects;
        url = "http://localhost:" + port + path;
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    public Issued create(UUID owner, UUID project, String workspace) {
        projects.get(owner,project);
        var existing = repo.workspace(owner,project,workspace);
        if (existing.isPresent()) {
            var link = existing.get();
            if (!link.revoked()) throw new ApiException(CONFLICT);
            return rotate(owner,link.id());
        }
        String secret = token();
        UUID id = UUID.randomUUID();
        repo.create(id,project,workspace,digest(secret));
        return new Issued(status(owner,id),secret);
    }

    public Issued rotate(UUID owner, UUID id) {
        status(owner,id);
        String secret = token();
        repo.reset(id,digest(secret));
        return new Issued(status(owner,id),secret);
    }

    public void revoke(UUID owner, UUID id) {
        status(owner,id);
        repo.reset(id,null);
    }

    public List<Status> list(UUID owner, UUID project) {
        projects.get(owner,project);
        return repo.links(owner,project).stream().map(this::view).toList();
    }

    public Status status(UUID owner, UUID id) {
        return view(repo.owned(owner,id).orElseThrow(() -> new ApiException(NOT_FOUND)));
    }

    private Status view(Link link) {
        boolean active = link.paired() && link.heartbeat().isAfter(OffsetDateTime.now().minusSeconds(90));
        return new Status(link.id(),link.projectId(),link.workspaceId(),url,
            active ? "ACTIVE" : link.paired() ? "EXPIRED" : "DISCONNECTED",
            link.heartbeat(),link.received(),link.lastError(),repo.networkMode(link.projectId()),
            com.projectpilot.validators.Guardrails.VERSION,link.expiresAt(),link.revoked());
    }

    Link authenticate(String token) {
        if (token == null || !token.matches("[a-f0-9]{64}")) throw new ApiException(UNAUTHORIZED);
        var hash = digest(token);
        var link = repo.authenticate(hash).orElseThrow(() -> new ApiException(UNAUTHORIZED));
        limit.check(hash);
        return link;
    }

    void check(Link link, String project, String workspace, boolean requirePair) {
        if (!link.projectId().toString().equals(project) || !link.workspaceId().equals(workspace))
            throw new ApiException(FORBIDDEN);
        if (requirePair && !link.paired()) throw new ApiException(CONFLICT);
    }

    @Transactional(noRollbackFor=ApiException.class)
    public Status connect(String token, Pair pair, boolean heartbeat) {
        var link = authenticate(token);
        try {
            check(link,pair.projectId().toString(),pair.workspaceId(),heartbeat);
        } catch (ApiException ex) {
            repo.error(link.id(),ex.status == FORBIDDEN ? "Workspace mismatch" : "Handshake required");
            throw ex;
        }
        repo.heartbeat(link.id());
        return view(repo.authenticate(digest(token)).orElseThrow());
    }

    public List<FileRow> files(UUID owner, UUID project) {
        projects.get(owner,project);
        return repo.files(project);
    }

    public List<Snapshot> history(UUID owner, UUID file, boolean latest) {
        var rows = repo.history(owner,file,latest);
        if (rows.isEmpty()) throw new ApiException(NOT_FOUND);
        return rows;
    }

    public List<Snapshot> page(UUID owner,UUID file,int page) {
        if(page<0 || page>1000000) throw new ApiException(BAD_REQUEST);
        var rows=repo.snapshots(owner,file,page,null);
        if(page==0 && rows.isEmpty()) throw new ApiException(NOT_FOUND);
        return rows;
    }
    public Snapshot version(UUID owner,UUID file,long revision) {
        return repo.snapshots(owner,file,0,revision).stream().findFirst().orElseThrow(()->new ApiException(NOT_FOUND));
    }

    public Progress progress(UUID owner, UUID receipt) {
        return repo.progress(owner,receipt).orElseThrow(() -> new ApiException(NOT_FOUND));
    }
}
