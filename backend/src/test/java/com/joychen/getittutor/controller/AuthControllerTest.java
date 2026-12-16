package com.joychen.getittutor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
    }

    @Test
    void registerSuccessAndDoesNotReturnPassword() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", "alice",
                "password", "Password123"
        ));

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.user.id").isNumber())
                .andExpect(jsonPath("$.data.user.username").value("alice"))
                .andExpect(jsonPath("$.data.user.isGuest").value(false))
                .andExpect(jsonPath("$.data.user.profileInitialized").value(false))
                .andReturn();

        String rawJson = result.getResponse().getContentAsString();
        assertThat(rawJson).doesNotContain("passwordHash");
        assertThat(rawJson).doesNotContain("\"password\"");
        assertThat(rawJson).doesNotContain("Password123");
    }

    @Test
    void registerDuplicateUsernameReturns409() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", "alice",
                "password", "Password123"
        ));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("用户名已被占用"));
    }

    @Test
    void registerInvalidParametersReturns400() throws Exception {
        String shortUsername = objectMapper.writeValueAsString(Map.of(
                "username", "ab",
                "password", "Password123"
        ));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(shortUsername))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        String longUsername = objectMapper.writeValueAsString(Map.of(
                "username", "a".repeat(33),
                "password", "Password123"
        ));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(longUsername))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        String shortPassword = objectMapper.writeValueAsString(Map.of(
                "username", "validuser",
                "password", "12345"
        ));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(shortPassword))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void loginSuccessAndWrongCredentialsUnified401() throws Exception {
        String registerBody = objectMapper.writeValueAsString(Map.of(
                "username", "alice",
                "password", "Password123"
        ));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.user.username").value("alice"))
                .andExpect(jsonPath("$.data.user.profileInitialized").value(false));

        String wrongPasswordBody = objectMapper.writeValueAsString(Map.of(
                "username", "alice",
                "password", "WrongPassword"
        ));
        MvcResult wrongPasswordResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(wrongPasswordBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("用户名或密码错误"))
                .andReturn();

        String nonExistentUserBody = objectMapper.writeValueAsString(Map.of(
                "username", "nobody_here",
                "password", "Password123"
        ));
        MvcResult nonExistentResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(nonExistentUserBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("用户名或密码错误"))
                .andReturn();

        JsonNode wp = objectMapper.readTree(wrongPasswordResult.getResponse().getContentAsString());
        JsonNode ne = objectMapper.readTree(nonExistentResult.getResponse().getContentAsString());
        assertThat(wp.get("message").asText()).isEqualTo(ne.get("message").asText());
    }

    @Test
    void meEndpointRequiresValidToken() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());

        String registerBody = objectMapper.writeValueAsString(Map.of(
                "username", "charlie",
                "password", "Secret123"
        ));
        MvcResult registerResult = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isOk())
                .andReturn();

        String token = objectMapper.readTree(registerResult.getResponse().getContentAsString())
                .path("data").path("token").asText();

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("charlie"))
                .andExpect(jsonPath("$.data.isGuest").value(false))
                .andExpect(jsonPath("$.data.profileInitialized").value(false));
    }
}
