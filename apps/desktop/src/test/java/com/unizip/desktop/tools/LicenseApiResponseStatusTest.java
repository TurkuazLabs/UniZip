/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/tools/LicenseApiResponseStatusTest.java
Amac: Lisans HTTP sonuc siniflandirmasini dogrulamak
Modul - Java
Version: 0.3.1
Aciklama: Yetki reddi, basarili cevap ve gecici sunucu hatasi regresyonlari
Bagimli Oldugu Katman: Test | Tool
*/
package com.unizip.desktop.tools;

import com.unizip.desktop.models.LicenseApiResponse;
import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseStatus;
import com.unizip.desktop.models.LicenseState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LicenseApiResponseStatusTest {
    private final LicenseApiTool api = new LicenseApiTool();
    private static final String PRO_BODY = """
            {"success":true,"edition":"pro","license_status":"active","token":"test-token","expires_at":"2099-01-01T00:00:00+00:00","offline_grace_days":7,"project_code":"UNIZIP","entitlement_type":"SOFTWARE_LICENSE"}
            """;

    @Test
    void productionRejectsInsecureOrAmbiguousEndpointsBeforeSending() {
        for (String endpoint : new String[]{
                "http://example.invalid/api", "http://127.0.0.1:8080",
                "file:///license", "https://user:secret@example.invalid/api",
                "https://example.invalid/api#fragment", "https://example.invalid/api?token=secret",
                "https://example.invalid:65536/api", "https:///missing-host"}) {
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> api.login(endpoint, "fixture@example.invalid", "fixture", "id", "name", "0.3.1"));
            assertFalse(failure.getMessage().contains("secret"));
        }
    }

    @Test
    void existingHttpsAndOpencartRoutesRemainCompatible() {
        assertEquals("https://example.invalid/api/validate",
                api.actionUri("https://example.invalid/api", "validate").toString());
        assertEquals(LicenseState.DEFAULT_API_BASE_URL + "/login",
                api.actionUri("", "login").toString());
        assertEquals(LicenseState.DEFAULT_API_BASE_URL + "/logout",
                api.actionUri(LicenseState.DEFAULT_API_BASE_URL + "/validate", "logout").toString());
    }

    @Test
    void fixtureHttpIsRestrictedToNumericIpv4Loopback() {
        LicenseApiTool fixture = new LicenseApiTool(true);
        assertEquals("http://127.0.0.1:8080/login",
                fixture.actionUri("http://127.0.0.1:8080", "login").toString());
        assertThrows(IllegalArgumentException.class,
                () -> fixture.actionUri("http://example.invalid", "login"));
        assertThrows(IllegalArgumentException.class,
                () -> fixture.actionUri("http://localhost", "login"));
    }

    @Test
    void authenticationDenialCannotGrantProEvenWithSuccessBody() throws Exception {
        for (int code : new int[]{401, 403}) {
            LicenseApiResponse denied = api.decodeResponse(code, PRO_BODY);
            assertFalse(denied.success());
            assertEquals(LicenseEdition.COMMUNITY, denied.edition());
            assertEquals(LicenseStatus.INVALID, denied.status());
            assertTrue(denied.accessToken().isEmpty());
        }
    }

    @Test
    void emptyDeniedBodyIsStillAuthoritative() throws Exception {
        LicenseApiResponse denied = api.decodeResponse(403, "");
        assertFalse(denied.success());
        assertEquals("HTTP_403", denied.code());
    }

    @Test
    void serverOutageRemainsConnectionFailure() {
        for (int code : new int[]{500, 502, 503, 504}) {
            assertThrows(LicenseApiConnectionException.class, () -> api.decodeResponse(code, PRO_BODY));
        }
    }

    @Test
    void otherHttpErrorsAreNotAcceptedAsEntitlements() {
        for (int code : new int[]{302, 400, 404, 429}) {
            assertThrows(IllegalStateException.class, () -> api.decodeResponse(code, PRO_BODY));
        }
    }

    @Test
    void normalResponseStillUsesExistingContract() throws Exception {
        LicenseApiResponse response = api.decodeResponse(200, PRO_BODY);
        assertTrue(response.success());
        assertEquals(LicenseEdition.PRO, response.edition());
        assertEquals(LicenseStatus.ACTIVE, response.status());
        assertEquals("test-token", response.accessToken());
    }

    @Test
    void rejectsMalformedOrAmbiguousSuccessResponses() {
        for (String body : new String[]{
                PRO_BODY.replace("\"success\":true", "\"success\":true,\"success\":false"),
                PRO_BODY.replace("\"success\":true", "\"success\":trueXYZ"),
                PRO_BODY.replace("\"success\":true", "\"success\":\"true\""),
                PRO_BODY.replace("\"success\":true", "\"other\":{\"success\":true}"),
                PRO_BODY.replace("\"edition\":\"pro\"", "\"edition\":\"unknown\""),
                PRO_BODY.replace("\"license_status\":\"active\",", ""),
                PRO_BODY.replace("\"expires_at\":\"2099-01-01T00:00:00+00:00\",", ""),
                PRO_BODY.replace("2099-01-01T00:00:00+00:00", "invalid-date"),
                PRO_BODY.replace("\"offline_grace_days\":7", "\"offline_grace_days\":-7"),
                PRO_BODY.replace("\"offline_grace_days\":7", "\"offline_grace_days\":7.5"),
                PRO_BODY.replace("\"offline_grace_days\":7", "\"offline_grace_days\":\"7\""),
                PRO_BODY.replace("\"offline_grace_days\":7", "\"offline_grace_days\":99999999999"),
                PRO_BODY.replace("\"offline_grace_days\":7,", ""),
                PRO_BODY.replace("UNIZIP", "OTHER"),
                PRO_BODY.replace("SOFTWARE_LICENSE", "GAME_ITEM"),
                "[" + PRO_BODY + "]", PRO_BODY + "{}", PRO_BODY + " ".repeat(65536),
                PRO_BODY.substring(0, PRO_BODY.lastIndexOf('}'))
        }) {
            assertThrows(IllegalStateException.class, () -> api.decodeResponse(200, body));
        }
    }

    @Test
    void actionContractsAndExplicitDenialRemainDistinct() throws Exception {
        String noToken = PRO_BODY.replace("\"token\":\"test-token\",", "");
        assertTrue(api.decodeResponse(200, noToken, "validate").success());
        assertThrows(IllegalStateException.class, () -> api.decodeResponse(200, noToken, "login"));
        LicenseApiResponse logout = api.decodeResponse(200, "{\"success\":true,\"code\":\"logged_out\"}", "logout");
        assertTrue(logout.success());
        assertEquals(LicenseEdition.COMMUNITY, logout.edition());
        LicenseApiResponse denial = api.decodeResponse(200, "{\"success\":false,\"edition\":\"pro\",\"token\":\"unexpected\"}");
        assertFalse(denial.success());
        assertEquals(LicenseEdition.COMMUNITY, denial.edition());
        assertTrue(denial.accessToken().isBlank());
    }
}
