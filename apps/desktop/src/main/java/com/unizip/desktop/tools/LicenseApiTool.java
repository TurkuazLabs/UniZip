/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/LicenseApiTool.java
Amac: Lisans API istek ve cevaplarini yonetmek
Modul - Java
Version: 0.3.1
Aciklama: HTTPS endpoint, redirect ve TLS hata siniri; HTTP yetki reddi ayrimi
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
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LicenseApiTool {
    private static final String PROJECT_CODE = "UNIZIP";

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
        return decodeResponse(response.statusCode(), response.body());
    }

    LicenseApiResponse decodeResponse(int statusCode, String body) throws LicenseApiConnectionException {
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
        return parseResponse(body);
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

    private LicenseApiResponse parseResponse(String json) {
        boolean success = readBoolean(json, "success");
        String statusText = readString(json, "license_status");
        if (statusText.isBlank()) {
            statusText = success ? "active" : "invalid";
        }
        return new LicenseApiResponse(
                success,
                readString(json, "code"),
                readString(json, "message"),
                readString(json, "token"),
                readString(json, "refresh_token"),
                readString(json, "customer_email"),
                LicenseEdition.fromText(readString(json, "edition")),
                LicenseStatus.fromText(statusText),
                readInstant(json, "expires_at"),
                readInt(json, "offline_grace_days", 7)
        );
    }

    private String jsonPair(String key, String value) {
        return "\"" + escapeJson(key) + "\":\"" + escapeJson(value) + "\"";
    }

    private String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    private String readString(String json, String key) {
        if (json == null || key == null) {
            return "";
        }
        Pattern pattern = Pattern.compile("\\\"" + Pattern.quote(key) + "\\\"\\s*:\\s*\\\"((?:\\\\.|[^\\\"])*)\\\"");
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) {
            return "";
        }
        return unescapeJson(matcher.group(1));
    }

    private boolean readBoolean(String json, String key) {
        if (json == null || key == null) {
            return false;
        }
        Pattern pattern = Pattern.compile("\\\"" + Pattern.quote(key) + "\\\"\\s*:\\s*(true|false|1|0)", Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) {
            return false;
        }
        String value = matcher.group(1).toLowerCase(Locale.ROOT);
        return "true".equals(value) || "1".equals(value);
    }

    private int readInt(String json, String key, int fallback) {
        if (json == null || key == null) {
            return fallback;
        }
        Pattern pattern = Pattern.compile("\\\"" + Pattern.quote(key) + "\\\"\\s*:\\s*(\\d+)");
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) {
            return fallback;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (Exception exception) {
            return fallback;
        }
    }

    private Instant readInstant(String json, String key) {
        try {
            String value = readString(json, key);
            return value.isBlank() ? null : Instant.parse(value);
        } catch (Exception exception) {
            return null;
        }
    }

    private String unescapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
