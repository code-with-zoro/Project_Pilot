package com.projectpilot;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class FoundationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    static final String AUTH = "/api/v1/auth/";
    static final String PROJECTS = "/api/v1/projects";
    static final String NAME = "{\"name\":\"Pilot\"}";

    String account(String name) {
        return "{\"email\":\"" + name + "@example.org\",\"password\":\"test-password-long\"}";
    }

    String field(MockHttpServletRequestBuilder request, int statusCode, String key) throws Exception {
        var result = mvc.perform(request.contentType("application/json"))
            .andExpect(status().is(statusCode)).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get(key).asText();
    }

    String register(String name) throws Exception {
        return "Bearer " + field(post(AUTH+"register").content(account(name)), 201, "accessToken");
    }

    @Test void rotatesRefresh() throws Exception {
        String name = java.util.UUID.randomUUID().toString();
        register(name);
        var token = field(post(AUTH+"login").content(account(name)), 200, "refreshToken");
        String body = "{\"refreshToken\":\"" + token + "\"}";
        field(post(AUTH+"refresh").content(body), 200, "accessToken");
        mvc.perform(post(AUTH+"refresh").contentType("application/json").content(body))
            .andExpect(status().isUnauthorized());
    }

    @Test void isolatesProjects() throws Exception {
        mvc.perform(get(PROJECTS)).andExpect(status().isUnauthorized());
        String owner = register(java.util.UUID.randomUUID().toString()), other = register(java.util.UUID.randomUUID().toString());
        String path = PROJECTS + "/" + field(post(PROJECTS).header("Authorization",owner)
            .content(NAME), 201, "id");
        mvc.perform(get(PROJECTS).header("Authorization",other)).andExpect(content().json("[]"));
        for (var request : java.util.List.of(get(path), patch(path).content(NAME), delete(path))) {
            mvc.perform(request.contentType("application/json").header("Authorization",other))
                .andExpect(status().isNotFound());
        }
        mvc.perform(patch(path).header("Authorization",owner).contentType("application/json")
            .content("{\"name\":\"Updated\"}")).andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization",owner)).andExpect(jsonPath("$.name").value("Updated"));
        mvc.perform(delete(path).header("Authorization",owner)).andExpect(status().isNoContent());
        mvc.perform(get(path).header("Authorization",owner)).andExpect(status().isNotFound());
    }
}
