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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
                "fixture-token", "", new DeviceFingerprintTool().deviceId(), "fixture-name",
                LicenseEdition.PRO, LicenseStatus.ACTIVE, Instant.now(), null, 7, ""));
        LicenseService license = service(repo);
        assertTrue(license.isProUsable());
        FeatureGateService gate = new FeatureGateService(license);
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertThrows(IllegalStateException.class, () -> gate.require(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertTrue(gate.isAllowed(AppFeature.ARCHIVE_CORE));
    }

    @Test
    void paidDecisionIsFreshAndCanBeRevoked() throws Exception {
        LicenseRepository repo = activeRepository();
        AtomicBoolean authorized = new AtomicBoolean(true);
        AtomicInteger calls = new AtomicInteger();
        FeatureGateService gate = new FeatureGateService(service(repo),
                PaidFeatureAuthorizationService.sessionBound((feature, session) -> {
                    calls.incrementAndGet();
                    assertEquals(AppFeature.PRIORITY_UPDATE_CHANNEL, feature);
                    return authorized.get();
                }));
        assertTrue(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        authorized.set(false);
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertThrows(IllegalStateException.class, () -> gate.require(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertEquals(3, calls.get());
    }

    @Test
    void communityAndNullNeverInvokePaidAuthority() {
        FeatureGateService gate = new FeatureGateService(service(new LicenseRepository(temp)),
                PaidFeatureAuthorizationService.sessionBound((feature, session) -> {
                    throw new AssertionError("unexpected paid call");
                }));
        for (AppFeature feature : AppFeature.values()) {
            if (feature.minimumEdition() == LicenseEdition.COMMUNITY) {
                assertDoesNotThrow(() -> gate.require(feature));
            }
        }
        assertFalse(gate.isAllowed(null));
    }

    @Test
    void edtNeverInvokesPotentiallyBlockingPaidAuthority() throws Exception {
        FeatureGateService gate = new FeatureGateService(service(activeRepository()),
                PaidFeatureAuthorizationService.sessionBound((feature, session) -> {
                    throw new AssertionError("unexpected EDT call");
                }));
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
            assertTrue(gate.isAllowed(AppFeature.ARCHIVE_CORE));
        });
    }

    @Test
    void unavailableAuthorityDeniesPaidWithoutBreakingCommunity() throws Exception {
        FeatureGateService gate = new FeatureGateService(service(activeRepository()),
                PaidFeatureAuthorizationService.sessionBound((feature, session) -> {
                    throw new IllegalStateException("fixture unavailable");
                }));
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertTrue(gate.isAllowed(AppFeature.AUTO_UPDATE));
        assertThrows(NullPointerException.class,
                () -> new FeatureGateService(service(new LicenseRepository(temp)), null));
    }

    @Test
    void signedOutOrForeignDeviceSessionNeverCallsPaidAuthority() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        AtomicInteger calls = new AtomicInteger();
        FeatureGateService gate = new FeatureGateService(service(repo),
                PaidFeatureAuthorizationService.sessionBound((feature, session) -> {
                    calls.incrementAndGet();
                    return true;
                }));
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        repo.save(activeState("foreign-device", "fixture-token"));
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        repo.save(activeState(new DeviceFingerprintTool().deviceId(), "fixture-token")
                .withRuntimeStatus(LicenseStatus.INVALID, ""));
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertEquals(0, calls.get());
    }

    @Test
    void positiveDecisionFromOldSessionIsDiscardedAfterLogoutOrAccountChange() throws Exception {
        for (boolean logout : new boolean[]{true, false}) {
            LicenseRepository repo = activeRepository();
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            FeatureGateService gate = new FeatureGateService(service(repo),
                    PaidFeatureAuthorizationService.sessionBound((feature, session) -> {
                entered.countDown();
                try {
                    return release.await(15, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }));
            try (var executor = Executors.newSingleThreadExecutor()) {
                var pending = executor.submit(() -> gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
                try {
                    assertTrue(entered.await(10, TimeUnit.SECONDS));
                    LicenseRepository other = LicenseRepositoryFixture.create(temp);
                    String device = new DeviceFingerprintTool().deviceId();
                    if (logout) other.save(LicenseState.community(LicenseState.DEFAULT_API_BASE_URL, device, "fixture"));
                    else other.save(activeState(device, "new-account-token"));
                    release.countDown();
                    assertFalse(pending.get(10, TimeUnit.SECONDS));
                } finally {
                    release.countDown();
                }
            }
        }
    }

    @Test
    void legacyCommunityEditionMayUseExplicitAuthorityWithoutLocalProClaim() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        String device = new DeviceFingerprintTool().deviceId();
        repo.save(new LicenseState(LicenseState.DEFAULT_API_BASE_URL, "fixture@example.invalid",
                "fixture-token", "", device, "fixture", LicenseEdition.COMMUNITY,
                LicenseStatus.ACTIVE, Instant.now(), null, 7, ""));
        LicenseService license = service(repo);
        assertFalse(license.isProUsable());
        assertTrue(new FeatureGateService(license,
                PaidFeatureAuthorizationService.sessionBound((feature, session) -> true))
                .isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
    }

    @Test
    void legacyUnboundPositiveDecisionIsNeverAccepted() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        FeatureGateService gate = new FeatureGateService(service(activeRepository()), feature -> {
            calls.incrementAndGet();
            return true;
        });
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        assertEquals(0, calls.get());
    }

    @Test
    void adapterBoundToOldSessionDeniesNewAccountAndEndpoint() throws Exception {
        LicenseRepository repo = activeRepository();
        LicenseService license = service(repo);
        PaidSessionContext original = new PaidSessionContext(license.currentState());
        assertFalse(original.toString().contains("fixture-token"));
        assertFalse(original.toString().contains(original.bindingId()));
        FeatureGateService gate = new FeatureGateService(license,
                PaidFeatureAuthorizationService.sessionBound((feature, session) ->
                        original.bindingId().equals(session.bindingId())));
        assertTrue(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        repo.save(license.currentState().withRuntimeStatus(LicenseStatus.OFFLINE, "fixture"));
        assertTrue(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        repo.save(activeState(new DeviceFingerprintTool().deviceId(), "new-account-token"));
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
        repo.save(activeState(new DeviceFingerprintTool().deviceId(), "fixture-token")
                .withApiBaseUrl("https://other.example.invalid"));
        assertFalse(gate.isAllowed(AppFeature.PRIORITY_UPDATE_CHANNEL));
    }

    private LicenseRepository activeRepository() throws Exception {
        LicenseRepository repo = LicenseRepositoryFixture.create(temp);
        repo.save(activeState(new DeviceFingerprintTool().deviceId(), "fixture-token"));
        return repo;
    }

    private LicenseState activeState(String device, String token) {
        return new LicenseState(LicenseState.DEFAULT_API_BASE_URL, "fixture@example.invalid",
                token, "", device, "fixture", LicenseEdition.PRO, LicenseStatus.ACTIVE,
                Instant.now(), null, 7, "");
    }

    private LicenseService service(LicenseRepository repo) {
        return new LicenseService(repo, new LicenseApiTool(), new DeviceFingerprintTool());
    }
}
