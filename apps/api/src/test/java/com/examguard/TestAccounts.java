package com.examguard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The first sign-in of an account that an administrator just created: its owner has to choose a new password. */
final class TestAccounts {

    static final String OWN_PASSWORD = "Own@1234567";

    private TestAccounts() {}

    /** Signs in once, so that tests with many users stay clear of the login limit, and returns the access token. */
    static String firstSignIn(MockMvc mockMvc, ObjectMapper json, String clientIp, String username, String firstPassword) throws Exception {
        JsonNode first = json.readTree(mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", clientIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "username", username, "password", firstPassword, "deviceFingerprint", "integration-test-device"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        mockMvc.perform(post("/api/v1/auth/change-password")
                        .header("Authorization", "Bearer " + first.get("accessToken").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", firstPassword, "newPassword", OWN_PASSWORD))))
                .andExpect(status().is2xxSuccessful());
        return json.readTree(mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", first.get("refreshToken").asText()))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("accessToken").asText();
    }
}
