/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/FeatureGateServiceTest.java
Amac: Runtime paid feature authority sinirini dogrulamak
Modul - Java JUnit
Version: 0.3.1
Aciklama: Default deny, fresh decision, EDT ve hata davranisi regresyonlari
Bagimli Oldugu Katman: Test | Service
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.AppFeature;
import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseState;
import com.unizip.desktop.models.LicenseStatus;
import com.unizip.desktop.repositories.LicenseRepository;
import com.unizip.desktop.repositories.LicenseRepositoryFixture;
import com.unizip.desktop.tools.DeviceFingerprintTool;
import com.unizip.desktop.tools.LicenseApiTool;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class FeatureGateServiceTest {
    @TempDir Path temp;

    @Test
    void legacyActiveProStateDoesNotGrantPaidAuthority() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        repo.save(new LicenseState(LicenseState.DEFAULT_API_BASE_URL, "fixture@example.invalid",
                "fixture-token", "", "fixture-device", "fixture-name",
                LicenseEdition.PRO, LicenseStatus.ACTIVE, Instant.now(), null, 7, ""));
        LicenseService license = service(repo);
        assertTrue(license.isProUsable());
        FeatureGateService gate = new FeatureGateService(license);
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertThrows(IllegalStateException.class, () -> gate.require(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertTrue(gate.isAllowed(AppFeature.ARCHIVE_CORE));
    }

    @Test
    void paidDecisionIsFreshAndCanBeRevoked() {
        AtomicBoolean authorized = new AtomicBoolean(true);
        AtomicInteger calls = new AtomicInteger();
        FeatureGateService gate = new FeatureGateService(service(new LicenseRepository(temp)), feature -> {
            calls.incrementAndGet();
            assertEquals(AppFeature.PRIORITY_UPDATE_CHANNEL, feature);
            return authorized.get();
        });
        assertTrue(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        authorized.set(false);
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertThrows(IllegalStateException.class, () -> gate.require(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertEquals(3, calls.get());
    }

    @Test
    void communityAndNullNeverInvokePaidAuthority() {
        FeatureGateService gate = new FeatureGateService(service(new LicenseRepository(temp)),
                feature -> { throw new AssertionError("unexpected paid call"); });
        for (AppFeature feature : AppFeature.values()) {
            if (feature.minimumEdition() == LicenseEdition.COMMUNITY) {
                assertDoesNotThrow(() -> gate.require(feature));
            }
        }
        assertFalse(gate.isAllowed(null));
    }

    @Test
    void edtNeverInvokesPotentiallyBlockingPaidAuthority() throws Exception {
        FeatureGateService gate = new FeatureGateService(service(new LicenseRepository(temp)),
                feature -> { throw new AssertionError("unexpected EDT call"); });
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
            assertTrue(gate.isAllowed(AppFeature.ARCHIVE_CORE));
        });
    }

    @Test
    void unavailableAuthorityDeniesPaidWithoutBreakingCommunity() {
        FeatureGateService gate = new FeatureGateService(service(new LicenseRepository(temp)),
                feature -> { throw new IllegalStateException("fixture unavailable"); });
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertTrue(gate.isAllowed(AppFeature.AUTO_UPDATE));
        assertThrows(NullPointerException.class,
                () -> new FeatureGateService(service(new LicenseRepository(temp)), null));
    }

    private LicenseService service(LicenseRepository repo) {
        return new LicenseService(repo, new LicenseApiTool(), new DeviceFingerprintTool());
    }
}
