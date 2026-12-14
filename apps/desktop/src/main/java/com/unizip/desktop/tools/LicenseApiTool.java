/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/LicenseApiTool.java
Amac: Lisans API istek ve cevaplarini yonetmek
Modul - Java
Version: 0.3.1
Aciklama: HTTPS, HTTP yetki reddi ve strict JSON response contract
Bagimli Oldugu Katman: Tool | Repo/Model
*/
package com.unizip.desktop.tools;

import com.unizip.desktop.models.LicenseApiResponse;
import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseStatus;
import com.unizip.desktop.models.LicenseState;
import javax.net.ssl.SSLException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.io.JsonStringEncoder;

public final class LicenseApiTool {
    private static final String PROJECT_CODE = "UNIZIP";
    private static final int MAX_RESPONSE_CHARS = 65536;
    private static final Set<String> TEXT_FIELDS = Set.of("code", "message", "token",
            "refresh_token", "customer_email", "edition", "license_status", "expires_at",
            "project_code", "entitlement_type");
    private static final JsonFactory JSON = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(16).maxStringLength(16384).maxNumberLength(32).build())
            .build()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .disable(JsonParser.Feature.INCLUDE_SOURCE_IN_LOCATION);

    private static final String OPENCART_ROUTE = "route=extension/module/turkuaz_entitlement_api";
    private final HttpClient httpClient;
    private final boolean allowFixtureHttp;

    public LicenseApiTool() {
        this(false);
    }

    // Package-private fixture seam; production construction never enables plaintext HTTP.
    LicenseApiTool(boolean allowFixtureHttp) {
        this.allowFixtureHttp = allowFixtureHttp;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(12))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public LicenseApiResponse login(
            String apiBaseUrl,
            String email,
            String password,
            String deviceId,
            String deviceName,
            String appVersion
    ) throws Exception {
        String payload = "{"
                + jsonPair("project_code", PROJECT_CODE) + ","
                + jsonPair("email", email) + ","
                + jsonPair("password", password) + ","
                + jsonPair("device_id", deviceId) + ","
                + jsonPair("device_name", deviceName) + ","
                + jsonPair("app_version", appVersion)
                + "}";
        return post(apiBaseUrl, "login", payload, "");
    }

    public LicenseApiResponse validate(String apiBaseUrl, String accessToken, String deviceId, String appVersion) throws Exception {
        String payload = "{"
                + jsonPair("project_code", PROJECT_CODE) + ","
                + jsonPair("token", accessToken) + ","
                + jsonPair("device_id", deviceId) + ","
                + jsonPair("app_version", appVersion)
                + "}";
        return post(apiBaseUrl, "validate", payload, accessToken);
    }

    public LicenseApiResponse logout(String apiBaseUrl, String accessToken, String deviceId) throws Exception {
        String payload = "{"
                + jsonPair("project_code", PROJECT_CODE) + ","
                + jsonPair("token", accessToken) + ","
                + jsonPair("device_id", deviceId)
                + "}";
        return post(apiBaseUrl, "logout", payload, accessToken);
    }

    private LicenseApiResponse post(String apiBaseUrl, String action, String jsonPayload, String accessToken) throws Exception {
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                .uri(actionUri(apiBaseUrl, action))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload));
        if (accessToken != null && !accessToken.isBlank()) {
            requestBuilder.header("Authorization", "Bearer " + accessToken);
        }
        HttpResponse<String> response;
        try {
            response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (SSLException exception) {
            // Certificate/TLS failures are not ordinary offline grace events.
            throw new IllegalStateException("Lisans sunucusu TLS dogrulamasi basarisiz", exception);
        } catch (java.io.IOException exception) {
            throw new LicenseApiConnectionException("Lisans sunucusuna baglanilamadi", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new LicenseApiConnectionException("Lisans sunucusu istegi kesildi", exception);
        }
        return decodeResponse(response.statusCode(), response.body(), action);
    }

    LicenseApiResponse decodeResponse(int statusCode, String body) throws LicenseApiConnectionException {
        return decodeResponse(statusCode, body, "validate");
    }

    LicenseApiResponse decodeResponse(int statusCode, String body, String action) throws LicenseApiConnectionException {
        // An explicit authentication/authorization denial is authoritative, not an outage.
        // Never trust entitlement claims from the body of a denied request.
        if (statusCode == 401 || statusCode == 403) {
            return new LicenseApiResponse(
                    false, "HTTP_" + statusCode,
                    "Lisans yetkisi reddedildi (HTTP " + statusCode + ")",
                    "", "", "", LicenseEdition.COMMUNITY, LicenseStatus.INVALID, null, 7);
        }
        if (statusCode >= 500) {
            throw new LicenseApiConnectionException("Lisans sunucusu gecici hata verdi: HTTP " + statusCode);
        }
        if (statusCode < 200 || statusCode >= 300) {
            throw new IllegalStateException("License API HTTP " + statusCode);
        }
        return parseResponse(body, action);
    }

    public String validateBaseUrl(String apiBaseUrl) {
        String base = apiBaseUrl == null || apiBaseUrl.isBlank()
                ? LicenseState.DEFAULT_API_BASE_URL : apiBaseUrl.trim();
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException exception) {
            throw invalidEndpoint();
        }
        boolean secure = "https".equalsIgnoreCase(uri.getScheme());
        boolean fixture = allowFixtureHttp && "http".equalsIgnoreCase(uri.getScheme())
                && "127.0.0.1".equals(uri.getHost());
        if ((!secure && !fixture) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null || uri.getPort() > 65535 || uri.getPort() == 0) {
            throw invalidEndpoint();
        }
        String query = uri.getRawQuery();
        if (query != null && !query.equals(OPENCART_ROUTE)
                && !query.equals(OPENCART_ROUTE + "/login")
                && !query.equals(OPENCART_ROUTE + "/validate")
                && !query.equals(OPENCART_ROUTE + "/logout")) {
            throw invalidEndpoint();
        }
        return base;
    }

    private IllegalArgumentException invalidEndpoint() {
        // Never echo a rejected URL, which may itself contain credentials.
        return new IllegalArgumentException("Gecerli HTTPS lisans API adresi gerekli");
    }

    URI actionUri(String apiBaseUrl, String action) {
        if (!"login".equals(action) && !"validate".equals(action) && !"logout".equals(action)) {
            throw new IllegalArgumentException("Gecersiz lisans API islemi");
        }
        String base = validateBaseUrl(apiBaseUrl);
        URI uri = URI.create(base);
        if (uri.getRawQuery() != null) {
            String prefix = base.substring(0, base.indexOf('?') + 1);
            return URI.create(prefix + OPENCART_ROUTE + "/" + action);
        }
        return URI.create(base + (base.endsWith("/") ? "" : "/") + action);
    }

    private LicenseApiResponse parseResponse(String json, String action) {
        if (json == null || json.length() > MAX_RESPONSE_CHARS) throw invalidResponse();
        Map<String, Object> fields = new HashMap<>();
        try (JsonParser parser = JSON.createParser(json)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) throw invalidResponse();
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) throw invalidResponse();
                String name = parser.currentName();
                JsonToken type = parser.nextToken();
                if (type == null) throw invalidResponse();
                if (TEXT_FIELDS.contains(name)) {
                    if (type != JsonToken.VALUE_STRING) throw invalidResponse();
                    fields.put(name, parser.getText());
                } else if ("success".equals(name)) {
                    if (type != JsonToken.VALUE_TRUE && type != JsonToken.VALUE_FALSE) throw invalidResponse();
                    fields.put(name, type == JsonToken.VALUE_TRUE);
                } else if ("offline_grace_days".equals(name)) {
                    if (type != JsonToken.VALUE_NUMBER_INT) throw invalidResponse();
                    fields.put(name, parser.getIntValue());
                } else {
                    // Ignore forward-compatible fields, never interpret nested claims.
                    parser.skipChildren();
                }
            }
            if (parser.nextToken() != null) throw invalidResponse();
        } catch (java.io.IOException exception) {
            // Parser messages may contain server-supplied credentials; do not propagate them.
            throw invalidResponse();
        }
        if (!(fields.get("success") instanceof Boolean success)) throw invalidResponse();
        String code = text(fields, "code");
        String message = text(fields, "message");
        if (!success || "logout".equals(action)) {
            return new LicenseApiResponse(success, code, message, "", "", "",
                    LicenseEdition.COMMUNITY, LicenseStatus.INVALID, null, 7);
        }
        String edition = text(fields, "edition");
        String status = text(fields, "license_status");
        String token = text(fields, "token");
        if (!Set.of("community", "pro").contains(edition)
                || !Set.of("active", "offline", "expired", "invalid").contains(status)
                || ("login".equals(action) && token.isBlank())
                || (fields.containsKey("project_code") && !PROJECT_CODE.equals(text(fields, "project_code")))
                || ("pro".equals(edition) && fields.containsKey("entitlement_type")
                    && !"SOFTWARE_LICENSE".equals(text(fields, "entitlement_type")))
                || !(fields.get("offline_grace_days") instanceof Integer grace) || grace <= 0) {
            throw invalidResponse();
        }
        Instant expiry;
        try {
            expiry = Instant.parse(text(fields, "expires_at"));
        } catch (java.time.format.DateTimeParseException exception) {
            throw invalidResponse();
        }
        return new LicenseApiResponse(true, code, message, token, text(fields, "refresh_token"),
                text(fields, "customer_email"), LicenseEdition.fromText(edition),
                LicenseStatus.fromText(status), expiry, grace);
    }

    private String text(Map<String, Object> fields, String name) {
        return (String) fields.getOrDefault(name, "");
    }

    private IllegalStateException invalidResponse() {
        return new IllegalStateException("Lisans API yaniti gecersiz");
    }

    private String jsonPair(String key, String value) {
        return "\"" + escapeJson(key) + "\":\"" + escapeJson(value) + "\"";
    }

    private String escapeJson(String value) {
        return new String(JsonStringEncoder.getInstance().quoteAsString(value == null ? "" : value));
    }
}
