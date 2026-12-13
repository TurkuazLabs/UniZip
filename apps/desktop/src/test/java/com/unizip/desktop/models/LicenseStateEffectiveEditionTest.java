/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/models/LicenseStateEffectiveEditionTest.java
Amac: Etkin lisans durumu regresyonlarini dogrulamak
Modul - Java
Version: 0.3.1
Aciklama: Expiry, grace, token, clock ve Community fallback
Bagimli Oldugu Katman: Test | Repo/Model
*/
package com.unizip.desktop.models;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LicenseStateEffectiveEditionTest {
    private static final Instant CHECKED = Instant.parse("2026-01-01T00:00:00Z");

    private LicenseState pro(LicenseStatus status, String token, Instant checked, Instant expires) {
        return new LicenseState("", "", token, "", "test-device", "test",
                LicenseEdition.PRO, status, checked, expires, 7, "");
    }

    @Test
    void validActiveAndOfflineProRemainUsable() {
        for (LicenseStatus status : new LicenseStatus[]{LicenseStatus.ACTIVE, LicenseStatus.OFFLINE}) {
            LicenseState state = pro(status, "test-token", CHECKED, CHECKED.plus(2, ChronoUnit.DAYS));
            assertEquals(LicenseEdition.PRO, state.effectiveEdition(CHECKED.plusSeconds(1)));
            assertEquals(status, state.effectiveStatus(CHECKED.plusSeconds(1)));
        }
    }

    @Test
    void expiryOverridesActiveAndOfflineGrace() {
        Instant expires = CHECKED.plusSeconds(60);
        for (LicenseStatus status : new LicenseStatus[]{LicenseStatus.ACTIVE, LicenseStatus.OFFLINE}) {
            LicenseState state = pro(status, "test-token", CHECKED, expires);
            assertEquals(LicenseEdition.PRO, state.effectiveEdition(expires.minusSeconds(1)));
            assertEquals(LicenseEdition.COMMUNITY, state.effectiveEdition(expires));
            assertEquals(LicenseStatus.EXPIRED, state.effectiveStatus(expires));
            assertFalse(state.isOfflineGraceValid(expires));
        }
    }

    @Test
    void staleActiveAndOfflineLoseAccessAfterExistingGrace() {
        Instant boundary = CHECKED.plus(7, ChronoUnit.DAYS);
        for (LicenseStatus status : new LicenseStatus[]{LicenseStatus.ACTIVE, LicenseStatus.OFFLINE}) {
            LicenseState state = pro(status, "test-token", CHECKED, null);
            assertEquals(LicenseEdition.PRO, state.effectiveEdition(boundary));
            assertEquals(LicenseEdition.COMMUNITY, state.effectiveEdition(boundary.plusSeconds(1)));
        }
    }

    @Test
    void missingTokenOrMissingValidationCannotGrantPro() {
        assertEquals(LicenseEdition.COMMUNITY,
                pro(LicenseStatus.ACTIVE, "", CHECKED, null).effectiveEdition(CHECKED));
        assertEquals(LicenseEdition.COMMUNITY,
                pro(LicenseStatus.ACTIVE, "test-token", null, null).effectiveEdition(CHECKED));
    }

    @Test
    void invalidAndExpiredCannotRegainAccessThroughOfflineGrace() {
        for (LicenseStatus status : new LicenseStatus[]{LicenseStatus.INVALID, LicenseStatus.EXPIRED}) {
            LicenseState state = pro(status, "test-token", CHECKED, null);
            assertFalse(state.isOfflineGraceValid(CHECKED));
            assertEquals(LicenseEdition.COMMUNITY, state.effectiveEdition(CHECKED));
        }
    }

    @Test
    void clockBeforeLastValidationFailsClosed() {
        LicenseState state = pro(LicenseStatus.ACTIVE, "test-token", CHECKED, null);
        assertEquals(LicenseStatus.INVALID, state.effectiveStatus(CHECKED.minusSeconds(1)));
        assertEquals(LicenseEdition.COMMUNITY, state.effectiveEdition(CHECKED.minusSeconds(1)));
    }

    @Test
    void communityWithoutTokenStillHasCommunityEdition() {
        LicenseState state = LicenseState.community("", "test-device", "test");
        assertEquals(LicenseEdition.COMMUNITY, state.effectiveEdition(CHECKED));
        assertEquals(LicenseStatus.OFFLINE, state.effectiveStatus(CHECKED));
    }
}
