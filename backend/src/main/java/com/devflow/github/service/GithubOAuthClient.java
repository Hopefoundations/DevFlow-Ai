package com.devflow.github.service;

import com.devflow.common.error.ApiException;
import com.devflow.config.DevFlowProperties;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Exchanges an OAuth authorization code for an access token (server-to-server, uses the client secret). */
@Component
public class GithubOAuthClient {

    private final RestClient rest;
    private final DevFlowProperties.Github cfg;

    public GithubOAuthClient(DevFlowProperties properties) {
        this.cfg = properties.github();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(15_000);
        this.rest = RestClient.builder().baseUrl(cfg.oauthBaseUrl()).requestFactory(factory).build();
    }

    public String exchangeCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", cfg.clientId());
        form.add("client_secret", cfg.clientSecret());
        form.add("code", code);
        form.add("redirect_uri", cfg.redirectUri());
        JsonNode body;
        try {
            body = rest.post().uri("/login/oauth/access_token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException e) {
            throw ApiException.badGateway("Could not complete GitHub authorization");
        }
        if (body == null || !body.path("access_token").isTextual()) {
            String err = body == null ? "empty response" : body.path("error_description").asText(body.path("error").asText("unknown error"));
            throw ApiException.badGateway("GitHub authorization failed: " + err);
        }
        return body.path("access_token").asText();
    }
}
