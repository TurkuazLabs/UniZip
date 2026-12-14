/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/repositories/LicenseRepositoryProtectionTest.java
Amac: DPAPI saklama, legacy migration ve fail-closed regresyonlari
Modul - Java
Version: 0.3.1
Aciklama: Gercek Windows DPAPI, protection failure ve strict schema fixture
Bagimli Oldugu Katman: Test | Repository | Tool
*/
package com.unizip.desktop.repositories;

import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.models.LicenseState;
import com.unizip.desktop.models.LicenseStatus;
import com.unizip.desktop.tools.LicenseRecordProtection;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class LicenseRepositoryProtectionTest {
    @TempDir Path temp;
    private static final String TOKEN = "fixture-secret-token";
    private static final String REFRESH = "fixture-refresh-token";
    private static final String EMAIL = "fixture@example.invalid";

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsDpapiRoundTripHasNoPlaintextAndLogoutRemovesCredentials() throws Exception {
        LicenseRepository repository = new LicenseRepository(temp);
        repository.save(active());
        String disk = Files.readString(repository.licensePath());
        assertTrue(disk.contains("dpapi-v1"));
        assertFalse(disk.contains(TOKEN));
        assertFalse(disk.contains(REFRESH));
        assertFalse(disk.contains(EMAIL));
        LicenseRepository other = new LicenseRepository(temp);
        LicenseState restored = other.load("fallback", "fallback");
        assertEquals(TOKEN, restored.accessToken());
        assertEquals(REFRESH, restored.refreshToken());
        assertEquals(EMAIL, restored.customerEmail());
        assertEquals("fixture\nmessage", restored.message());
        other.compareAndSave(other.snapshot("fallback", "fallback"),
                LicenseState.community(restored.apiBaseUrl(), "device", "name"));
        assertFalse(repository.load("fallback", "fallback").hasToken());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void legacyMigrationPreservesSessionAndNewRevision() throws Exception {
        LicenseRepository repository = new LicenseRepository(temp);
        Files.writeString(repository.licensePath(), legacy());
        LicenseRepository.Snapshot migrated = repository.snapshot("fallback", "fallback");
        String protectedContent = Files.readString(repository.licensePath());
        assertFalse(protectedContent.contains(TOKEN));
        assertFalse(protectedContent.contains(REFRESH));
        assertFalse(protectedContent.contains(EMAIL));
        assertEquals(TOKEN, migrated.state().accessToken());
        assertEquals("device", migrated.state().deviceId());
        assertEquals(LicenseEdition.PRO, migrated.state().edition());
        assertEquals(7, migrated.state().offlineGraceDays());
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"), migrated.state().lastCheckedAt());
        assertEquals(TOKEN, new LicenseRepository(temp).snapshot("fallback", "fallback").state().accessToken());
        assertEquals(protectedContent, Files.readString(repository.licensePath()));
        repository.compareAndSave(migrated, LicenseState.community(migrated.state().apiBaseUrl(), "device", "name"));
        assertFalse(repository.load("fallback", "fallback").hasToken());
    }

    @Test
    void failedMigrationDoesNotOverwriteOriginalOrExposeTokenThroughLoad() throws Exception {
        LicenseRepository repository = new LicenseRepository(temp, new LicenseRecordProtection() {
            public boolean available() { return true; }
            public String protect(String plaintext) throws IOException { throw new IOException("fixture failure"); }
            public String unprotect(String protectedRecord) throws IOException { throw new IOException("fixture failure"); }
        });
        Files.writeString(repository.licensePath(), legacy());
        byte[] previous = Files.readAllBytes(repository.licensePath());
        assertThrows(IOException.class, () -> repository.snapshot("fallback", "fallback"));
        assertFalse(repository.load("fallback", "fallback").hasToken());
        assertThrows(IOException.class, () -> repository.save(active()));
        assertArrayEquals(previous, Files.readAllBytes(repository.licensePath()));
    }

    @Test
    void unsupportedPlatformNeverPersistsCredentialsInPlaintext() throws Exception {
        LicenseRepository repository = new LicenseRepository(temp, new LicenseRecordProtection() {
            public boolean available() { return false; }
            public String protect(String plaintext) { throw new AssertionError("unexpected protection"); }
            public String unprotect(String protectedRecord) throws IOException { throw new IOException("unavailable"); }
        });
        repository.save(LicenseState.community(LicenseState.DEFAULT_API_BASE_URL, "device", "name"));
        byte[] previous = Files.readAllBytes(repository.licensePath());
        assertThrows(IOException.class, () -> repository.save(active()));
        assertArrayEquals(previous, Files.readAllBytes(repository.licensePath()));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void corruptOrMixedEnvelopeNeverFallsBackToLegacyCredentials() throws Exception {
        LicenseRepository repository = new LicenseRepository(temp);
        for (String body : new String[]{
                "license:\n  credential_format: \"dpapi-v1\"\n  protected_state: \"not-valid-base64!\"\n",
                "license:\n  credential_format: \"unknown\"\n  protected_state: \"AAAA\"\n",
                legacy() + "  credential_format: \"dpapi-v1\"\n  protected_state: \"AAAA\"\n",
                legacy() + "  access_token: \"duplicate\"\n"}) {
            Files.writeString(repository.licensePath(), body);
            assertThrows(IOException.class, () -> repository.snapshot("fallback", "fallback"));
            assertEquals(LicenseEdition.COMMUNITY, repository.load("fallback", "fallback").edition());
            assertFalse(repository.load("fallback", "fallback").hasToken());
            assertEquals(body, Files.readString(repository.licensePath()));
        }
    }

    @Test
    void malformedEntitlementFieldsNeverMigrateOrGrantPro() throws Exception {
        LicenseRepository repository = LicenseRepositoryFixture.create(temp);
        for (String body : malformedEntitlements()) {
            Files.writeString(repository.licensePath(), body);
            assertThrows(IOException.class, () -> repository.snapshot("fallback", "fallback"));
            assertEquals(LicenseEdition.COMMUNITY, repository.load("fallback", "fallback").effectiveEdition(Instant.now()));
            assertFalse(repository.load("fallback", "fallback").hasToken());
            assertEquals(body, Files.readString(repository.licensePath()));
        }
    }

    @Test
    void malformedDecryptedEntitlementNeverGrantsPro() throws Exception {
        String envelope = "license:\n  credential_format: \"dpapi-v1\"\n  protected_state: \"fixture\"\n";
        for (String body : malformedEntitlements()) {
            LicenseRepository repository = new LicenseRepository(temp, new LicenseRecordProtection() {
                public boolean available() { return true; }
                public String protect(String plaintext) { throw new AssertionError("unexpected write"); }
                public String unprotect(String protectedRecord) { return body; }
            });
            Files.writeString(repository.licensePath(), envelope);
            assertThrows(IOException.class, () -> repository.snapshot("fallback", "fallback"));
            assertFalse(repository.load("fallback", "fallback").hasToken());
            assertEquals(envelope, Files.readString(repository.licensePath()));
        }
    }

    @Test
    void legacyCredentialsWithoutOriginalEndpointOrDeviceNeverMigrate() throws Exception {
        LicenseRepository repository = LicenseRepositoryFixture.create(temp);
        for (String body : new String[]{
                legacy().replace("  device_id: \"device\"\n", ""),
                legacy().replace("device_id: \"device\"", "device_id: \"\""),
                legacy().replace("  api_base_url: \"" + LicenseState.DEFAULT_API_BASE_URL + "\"\n", ""),
                legacy().replace("api_base_url: \"" + LicenseState.DEFAULT_API_BASE_URL + "\"", "api_base_url: \"\""),
                legacy().replace("edition: \"pro\"", "edition: \"community\"")
                        .replace("  device_id: \"device\"\n", "")}) {
            Files.writeString(repository.licensePath(), body);
            assertThrows(IOException.class, () -> repository.snapshot("fallback", "fallback"));
            assertFalse(repository.load("fallback", "fallback").hasToken());
            assertEquals(body, Files.readString(repository.licensePath()));
        }
    }

    @Test
    void explicitUnlimitedExpiryRemainsCompatible() throws Exception {
        LicenseRepository repository = LicenseRepositoryFixture.create(temp);
        Files.writeString(repository.licensePath(), legacy());
        LicenseState restored = repository.snapshot("fallback", "fallback").state();
        assertNull(restored.expiresAt());
        assertEquals(TOKEN, restored.accessToken());
        assertEquals(7, restored.offlineGraceDays());
        assertEquals(LicenseEdition.PRO, restored.effectiveEdition(Instant.parse("2026-01-02T00:00:00Z")));
    }

    private String[] malformedEntitlements() {
        return new String[]{
                legacy().replace("expires_at: \"\"", "expires_at: \"invalid-date\""),
                legacy().replace("  expires_at: \"\"\n", ""),
                legacy().replace("2026-01-01T00:00:00Z", "invalid-date"),
                legacy().replace("offline_grace_days: 7", "offline_grace_days: 0"),
                legacy().replace("offline_grace_days: 7", "offline_grace_days: -1"),
                legacy().replace("offline_grace_days: 7", "offline_grace_days: invalid"),
                legacy().replace("offline_grace_days: 7", "offline_grace_days: 999999999999"),
                legacy().replace("  offline_grace_days: 7\n", ""),
                legacy().replace("status: \"active\"", "status: \"\"")
        };
    }

    private LicenseState active() {
        return new LicenseState(LicenseState.DEFAULT_API_BASE_URL, EMAIL, TOKEN, REFRESH,
                "device", "name", LicenseEdition.PRO, LicenseStatus.ACTIVE,
                Instant.now(), null, 7, "fixture\nmessage");
    }

    private String legacy() {
        return "license:\n  api_base_url: \"" + LicenseState.DEFAULT_API_BASE_URL + "\"\n"
                + "  customer_email: \"" + EMAIL + "\"\n  access_token: \"" + TOKEN + "\"\n"
                + "  refresh_token: \"" + REFRESH + "\"\n  device_id: \"device\"\n"
                + "  device_name: \"name\"\n  edition: \"pro\"\n  status: \"active\"\n"
                + "  last_checked_at: \"2026-01-01T00:00:00Z\"\n  expires_at: \"\"\n"
                + "  offline_grace_days: 7\n  message: \"fixture\"\n";
    }
}
