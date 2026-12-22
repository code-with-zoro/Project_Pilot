package com.projectpilot.services;

import com.projectpilot.config.ai.CredentialVault;
import com.projectpilot.dtos.request.ProviderRequests.*;
import com.projectpilot.dtos.response.ProviderView;
import com.projectpilot.entities.*;
import com.projectpilot.enums.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.*;
import java.net.URI;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
public class ProviderService {
    private final ProjectRepository projects;
    private final ProviderRepository providers;
    private final CredentialVault vault;

    public ProviderService(ProjectRepository projects, ProviderRepository providers, CredentialVault vault) {
        this.projects = projects;
        this.providers = providers;
        this.vault = vault;
    }

    private ProjectEntity project(UUID owner, UUID id) {
        return projects.getByIdAndOwnerId(id, owner).orElseThrow(() -> new ApiException(NOT_FOUND));
    }

    private AiProviderConfigEntity owned(UUID owner, UUID id) {
        return providers.owned(owner, id).orElseThrow(() -> new ApiException(NOT_FOUND));
    }

    public ProviderView create(UUID owner, Create input) {
        project(owner, input.projectId());
        var a = new AiProviderConfigEntity();
        a.projectId = input.projectId();
        a.provider = input.provider();
        a.purpose = input.purpose();
        a.baseUrl = a.provider.endpoint;
        a.timeoutSeconds = 30;
        a.maxTokens = 1024;
        apply(a, input.settings());
        return view(providers.save(a));
    }

    public List<ProviderView> list(UUID owner, UUID projectId) {
        project(owner, projectId);
        return providers.findByProjectId(projectId).stream().map(this::view).toList();
    }

    public ProviderView update(UUID owner, UUID id, Settings input) {
        var a = owned(owner, id);
        apply(a, input);
        return view(a);
    }

    public void delete(UUID owner, UUID id) {
        providers.delete(owned(owner, id));
    }

    public Policy policy(UUID owner, UUID id) {
        var p=project(owner,id);
        return new Policy(p.localOnly,Mode.valueOf(p.networkMode));
    }

    public Policy policy(UUID owner, UUID id, Policy input) {
        var project = project(owner, id);
        if(input.mode()==null && input.localOnly()==null) throw new ApiException(BAD_REQUEST);
        Mode mode=input.mode()!=null ? input.mode() : input.localOnly()?Mode.OFFLINE:Mode.HOSTED;
        if(input.localOnly()!=null && input.localOnly()!=(mode!=Mode.HOSTED)) throw new ApiException(BAD_REQUEST);
        project.networkMode=mode.name();
        project.localOnly=mode!=Mode.HOSTED;
        if (project.localOnly) {
            providers.findByProjectId(id).stream().filter(a -> !a.provider.local())
                .forEach(a -> a.selected = false);
        }
        return new Policy(project.localOnly,mode);
    }

    public ProviderView select(UUID owner, UUID projectId, UUID id) {
        var project = project(owner, projectId);
        var a = owned(owner, id);
        authorize(project, a);
        providers.findByProjectIdAndPurposeAndSelectedTrue(projectId, a.purpose)
            .ifPresent(previous -> previous.selected = false);
        a.selected = true;
        return view(a);
    }

    public AiProviderConfigEntity forTest(UUID owner, UUID id) {
        var a = owned(owner, id);
        authorize(project(owner, a.projectId), a);
        return a;
    }

    public AiProviderConfigEntity selected(UUID owner, UUID projectId, Purpose purpose) {
        var project = project(owner, projectId);
        var a = providers.findByProjectIdAndPurposeAndSelectedTrue(projectId, purpose)
            .orElseThrow(() -> new ApiException(CONFLICT));
        authorize(project, a);
        return a;
    }

    private void authorize(ProjectEntity project, AiProviderConfigEntity a) {
        if (!project.id.equals(a.projectId)) throw new ApiException(NOT_FOUND);
        if (project.localOnly && !a.provider.local()) throw new ApiException(FORBIDDEN);
    }

    private void apply(AiProviderConfigEntity a, Settings s) {
        if (s.model() != null) a.model = s.model().strip();
        if (a.model == null || a.model.isBlank()) throw new ApiException(BAD_REQUEST);
        if (s.baseUrl() != null) {
            if (!a.provider.local()) throw new ApiException(BAD_REQUEST);
            String url = localUrl(s.baseUrl());
            if (!url.equals(a.baseUrl) && a.encryptedKey != null && s.apiKey() == null)
                throw new ApiException(BAD_REQUEST);
            a.baseUrl = url;
        }
        if (a.baseUrl == null) throw new ApiException(BAD_REQUEST);
        if (s.apiKey() != null) {
            if (!s.apiKey().matches("[!-~]*")) throw new ApiException(BAD_REQUEST);
            a.encryptedKey = s.apiKey().isEmpty() ? null :
                vault.encrypt(s.apiKey(), a.projectId + "|" + a.provider + "|" + a.baseUrl);
        }
        if (!a.provider.local() && a.encryptedKey == null) throw new ApiException(BAD_REQUEST);
        if (s.timeoutSeconds() != null) a.timeoutSeconds = s.timeoutSeconds();
        if (a.purpose == Purpose.EMBEDDING && (!a.provider.embeddings ||
            s.temperature() != null || s.maxTokens() != null)) throw new ApiException(BAD_REQUEST);
        if (s.maxTokens() != null) a.maxTokens = s.maxTokens();
        if (s.temperature() != null) a.temperature = s.temperature();
        if (Boolean.TRUE.equals(s.clearTemperature())) a.temperature = null;
        if (a.provider == Provider.CLAUDE && a.temperature != null && a.temperature > 1)
            throw new ApiException(BAD_REQUEST);
    }

    private String localUrl(String url) {
        if (!url.matches("https?://(localhost|127[.]0[.]0[.]1):[0-9]{1,5}(/[a-zA-Z0-9_-]+)*/?"))
            throw new ApiException(BAD_REQUEST);
        int port = URI.create(url).getPort();
        if (port < 1 || port > 65535) throw new ApiException(BAD_REQUEST);
        return url.replaceFirst("/$", "");
    }

    private ProviderView view(AiProviderConfigEntity a) {
        return new ProviderView(a.id, a.projectId, a.provider, a.purpose, a.model, a.baseUrl,
            a.encryptedKey != null, a.temperature, a.purpose == Purpose.CHAT ? a.maxTokens : null,
            a.timeoutSeconds, a.selected, !a.provider.local(), a.provider.embeddings);
    }
}
