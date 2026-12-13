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
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LicenseApiResponseStatusTest {
    private final LicenseApiTool api = new LicenseApiTool();
    private static final String PRO_BODY = """
            {"success":true,"edition":"pro","license_status":"active","token":"test-token"}
            """;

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
}
