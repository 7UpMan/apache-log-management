package com.s4apps.logpipe.crm;

import com.s4apps.logpipe.SecretsConfig;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// HTTP client wrapper for the EspoCRM REST API v1.
//
// Authentication uses EspoCRM's API-key mechanism: every request includes an
// "X-Api-Key" header. The key is read from secrets.properties (espocrm.apiKey).
//
// The LinkedIn action entity name defaults to "CLinkedInAction" (the custom
// entity name in our EspoCRM installation). Override with espocrm.linkedInActionEntity
// in secrets.properties if your installation uses a different name.
//
// Implements AutoCloseable so it can be used in try-with-resources, though
// Java's HttpClient does not require an explicit close.
public class EspoCrmConnection implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(EspoCrmConnection.class);
    private static final String JSON_CONTENT_TYPE = "application/json";
    private static final String DEFAULT_LINKEDIN_ENTITY = "CLinkedInAction";

    private final String baseApiUrl;
    private final String apiKey;
    private final HttpClient httpClient;
    private final String linkedInActionEntity;

    public EspoCrmConnection(SecretsConfig secrets) {
        String host = require(secrets, "espocrm.host");
        this.apiKey = require(secrets, "espocrm.apiKey");
        this.baseApiUrl = normalizeApiBase(host);
        this.linkedInActionEntity = resolveLinkedInEntity(secrets);
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        LOGGER.info("EspoCRM client initialized for {} (entity: {})", baseApiUrl, linkedInActionEntity);
    }

    public List<LinkedInAction> getAssociatedLinkedInActions(String uniqueId) throws IOException, InterruptedException {
        if (uniqueId == null || uniqueId.isBlank()) return List.of();

        Map<String, String> params = new LinkedHashMap<>();
        params.put("select", "id,actionType,uniqueId,description,leadId");
        params.put("maxSize", "200");
        params.put("where[0][type]", "equals");
        params.put("where[0][attribute]", "uniqueId");
        params.put("where[0][value]", uniqueId);

        JSONObject payload = new JSONObject(sendGet(buildUrl(linkedInActionEntity, params)).body());
        JSONArray list = payload.optJSONArray("list");

        List<LinkedInAction> results = new ArrayList<>();
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                results.add(LinkedInAction.fromJson(list.getJSONObject(i)));
            }
        }
        return results;
    }

    public String createLinkedInAction(LinkedInAction action) throws IOException, InterruptedException {
        if (action == null) throw new IllegalArgumentException("LinkedInAction must not be null");

        String url = buildUrl(linkedInActionEntity, Map.of());
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("X-Api-Key", apiKey)
                .header("Accept", JSON_CONTENT_TYPE)
                .header("Content-Type", JSON_CONTENT_TYPE)
                .POST(HttpRequest.BodyPublishers.ofString(action.toJson().toString()))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        ensureSuccess(response, "POST", url);

        JSONObject payload = new JSONObject(response.body());
        String id = payload.optString("id", null);
        if (id != null) action.setId(id);
        return id;
    }

    @Override
    public void close() {
        // HttpClient does not require explicit close.
    }

    private HttpResponse<String> sendGet(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("X-Api-Key", apiKey)
                .header("Accept", JSON_CONTENT_TYPE)
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        ensureSuccess(response, "GET", url);
        return response;
    }

    private void ensureSuccess(HttpResponse<String> response, String method, String url) throws IOException {
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw new IOException("EspoCRM " + method + " " + url + " status=" + status + " body=" + response.body());
        }
    }

    private String buildUrl(String entity, Map<String, String> params) {
        StringBuilder sb = new StringBuilder(baseApiUrl).append('/').append(entity);
        if (!params.isEmpty()) {
            sb.append('?');
            boolean first = true;
            for (Map.Entry<String, String> e : params.entrySet()) {
                if (!first) sb.append('&');
                first = false;
                sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
            }
        }
        return sb.toString();
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String normalizeApiBase(String host) {
        String trimmed = host.endsWith("/") ? host.substring(0, host.length() - 1) : host;
        return trimmed.endsWith("/api/v1") ? trimmed : trimmed + "/api/v1";
    }

    private static String require(SecretsConfig secrets, String key) {
        String value = secrets.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required EspoCRM secret: " + key);
        }
        return value;
    }

    private static String resolveLinkedInEntity(SecretsConfig secrets) {
        String value = secrets.get("espocrm.linkedInActionEntity");
        return (value == null || value.isBlank()) ? DEFAULT_LINKEDIN_ENTITY : value;
    }
}
