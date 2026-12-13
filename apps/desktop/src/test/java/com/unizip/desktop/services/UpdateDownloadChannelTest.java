/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/UpdateDownloadChannelTest.java
Amac: Indirme oncesi fresh channel kararini dogrulamak
Modul - Java
Version: 0.3.1
Aciklama: Lisans kaybi, gecersiz policy, normal ve public beta compatibility
Bagimli Oldugu Katman: Test | Service
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.UpdateConfig;
import com.unizip.desktop.models.UpdateManifest;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class UpdateDownloadChannelTest {
    private final UpdateConfig config = new UpdateConfig(true, true, false, "stable",
            "https://updates.example.invalid/stable/update.yml",
            "https://updates.example.invalid/{channel}/update.yml");

    private UpdateManifest manifest(String channel) {
        return new UpdateManifest("UNIZIP", "1.0.0", channel, false, "0.0.0",
                "https://updates.example.invalid/" + channel + "/package.zip",
                "0".repeat(64), 1, "", "");
    }

    @Test
    void previouslyOfferedPriorityIsRejectedAfterEntitlementLoss() {
        AtomicReference<String> channel = new AtomicReference<>("priority");
        AtomicInteger calls = new AtomicInteger();
        UpdateSourcePolicyService policy = currentConfig -> {
            calls.incrementAndGet();
            return currentConfig.sourceFor(channel.get());
        };
        UpdateManifest offer = manifest("priority");
        assertDoesNotThrow(() -> UpdateService.requireDownloadChannel(policy, config, offer));
        channel.set("stable");
        assertThrows(IllegalStateException.class,
                () -> UpdateService.requireDownloadChannel(policy, config, offer));
        assertEquals(2, calls.get());
        assertDoesNotThrow(() -> UpdateService.requireDownloadChannel(policy, config, manifest("stable")));
    }

    @Test
    void communityCanDownloadStableButNotPriority() {
        UpdateSourcePolicyService policy = new CommunityUpdateSourcePolicyService();
        assertDoesNotThrow(() -> UpdateService.requireDownloadChannel(policy, config, manifest("stable")));
        assertThrows(IllegalStateException.class,
                () -> UpdateService.requireDownloadChannel(policy, config, manifest("priority")));
    }

    @Test
    void missingOrFailedPolicyCannotAuthorizeDownload() {
        assertThrows(IllegalStateException.class,
                () -> UpdateService.requireDownloadChannel(ignored -> null, config, manifest("stable")));
        assertThrows(IllegalStateException.class,
                () -> UpdateService.requireDownloadChannel(ignored -> {
                    throw new IllegalStateException("unavailable");
                }, config, manifest("priority")));
    }

    @Test
    void publicConfiguredBetaRemainsUsable() {
        UpdateConfig beta = new UpdateConfig(true, false, false, "beta",
                "https://updates.example.invalid/beta/update.yml",
                "https://updates.example.invalid/{channel}/update.yml");
        assertDoesNotThrow(() -> UpdateService.requireDownloadChannel(
                new CommunityUpdateSourcePolicyService(), beta, manifest("beta")));
    }
}
