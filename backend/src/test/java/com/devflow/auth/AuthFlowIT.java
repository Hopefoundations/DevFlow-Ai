package com.devflow.auth;

import com.devflow.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthFlowIT extends IntegrationTestBase {

    @Test
    void registerSetsSecureRefreshCookieAndReturnsProfile() throws Exception {
        String email = "reg-" + System.nanoTime() + "@example.com";
        MvcResult res = mvc.perform(post("/api/auth/register").with(randomIp()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD, "displayName", "Reg"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.password").doesNotExist())
                .andReturn();

        String setCookie = res.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("devflow_refresh=", "HttpOnly", "SameSite=Strict", "Path=/api/auth");

        String token = body(res).get("accessToken").asText();
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void rejectsInvalidRegistrationsAndDuplicates() throws Exception {
        mvc.perform(post("/api/auth/register").with(randomIp()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", "not-an-email", "password", "short", "displayName", "x"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.password").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists());

        Session s = register("Dup");
        mvc.perform(post("/api/auth/register").with(randomIp()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", s.email(), "password", PASSWORD, "displayName", "Dup"))))
                .andExpect(status().isConflict());
    }

    @Test
    void loginRequiresCorrectPassword() throws Exception {
        Session s = register("Login");
        mvc.perform(post("/api/auth/login").with(randomIp()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", s.email(), "password", "WrongPass1"))))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(randomIp()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", s.email().toUpperCase(), "password", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void protectedEndpointsRequireValidToken() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void nonAdminCannotUseAdminEndpoints() throws Exception {
        Session s = register("Plain");
        mvc.perform(auth(get("/api/admin/users"), s)).andExpect(status().isForbidden());
    }

    @Test
    void refreshRotatesTokensAndDetectsReuse() throws Exception {
        Session s = register("Rotate");

        MvcResult first = mvc.perform(post("/api/auth/refresh").with(randomIp()).cookie(cookie(s.refreshCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();
        String rotated = refreshCookie(first);
        assertThat(rotated).isNotBlank().isNotEqualTo(s.refreshCookie());

        // Re-using the old (already rotated) token is treated as theft: the whole family is revoked.
        mvc.perform(post("/api/auth/refresh").with(randomIp()).cookie(cookie(s.refreshCookie())))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").with(randomIp()).cookie(cookie(rotated)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesRefreshToken() throws Exception {
        Session s = register("Logout");
        mvc.perform(post("/api/auth/logout").with(randomIp()).cookie(cookie(s.refreshCookie())))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(post("/api/auth/refresh").with(randomIp()).cookie(cookie(s.refreshCookie())))
                .andExpect(status().isUnauthorized());
    }
}
