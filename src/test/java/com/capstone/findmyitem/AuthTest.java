package com.capstone.findmyitem;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"local", "preview"})
@Transactional
class AuthTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void signupLoginAndAuthorize() throws Exception {
        String signup = """
                {"email":"Student@example.org","nickname":"student","password":"test-password","role":"ADMIN"}
                """;
        String login = """
                {"email":"student@example.org","password":"test-password"}
                """;
        mvc.perform(post("/api/auth/signup").contentType("application/json").content(signup))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("USER"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());
        mvc.perform(post("/api/auth/signup").contentType("application/json").content(signup.toLowerCase()))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/auth/login").contentType("application/json").content(login.replace("test-", "wrong-")))
                .andExpect(status().isUnauthorized());
        var response = mvc.perform(post("/api/auth/login").contentType("application/json").content(login))
                .andExpect(status().isOk()).andReturn().getResponse();
        String auth = "Bearer " + json.readTree(response.getContentAsString()).at("/data/accessToken").asText();
        mvc.perform(get("/api/me").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.nickname").value("student"));
        mvc.perform(get("/api/me").header("Authorization", auth + "bad")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/storage-records").header("Authorization", auth)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/me").header("Authorization", auth).contentType("application/json")
                        .content("{\"nickname\":\"새 이름\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("USER"))
                .andExpect(jsonPath("$.data.nickname").value("새 이름"));
        mvc.perform(patch("/api/me").header("Authorization",auth).contentType("application/json")
                        .content("{\"nickname\":\"  \"}"))
                .andExpect(status().isBadRequest());
        var another = mvc.perform(post("/api/auth/login").contentType("application/json").content(login))
                .andExpect(status().isOk()).andReturn().getResponse();
        var otherToken = "Bearer " + json.readTree(another.getContentAsString()).at("/data/accessToken").asText();
        mvc.perform(post("/api/auth/logout").header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(get("/api/me").header("Authorization", auth)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", otherToken)).andExpect(status().isOk());
    }
}
