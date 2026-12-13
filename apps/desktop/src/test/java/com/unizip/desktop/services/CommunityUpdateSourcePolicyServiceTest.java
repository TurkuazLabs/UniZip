/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/CommunityUpdateSourcePolicyServiceTest.java
Amac: Community update channel regresyonlari
Modul - Java
Version: 0.3.1
Aciklama: Stable, public configured channel ve reserved priority reddi
Bagimli Oldugu Katman: Test | Service
*/
package com.unizip.desktop.services;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.unizip.desktop.models.UpdateConfig;
import com.unizip.desktop.models.UpdateSource;
import org.junit.jupiter.api.Test;

final class CommunityUpdateSourcePolicyServiceTest {
    private static final String STABLE_URL = "https://updates.example.invalid/stable/update.yml";
    private static final String TEMPLATE_URL = "https://updates.example.invalid/{channel}/update.yml";

    @Test
    void reservedPriorityConfigurationFallsBackToStable() {
        UpdateConfig config = new UpdateConfig(true, true, false, "priority",
                "https://updates.example.invalid/priority/update.yml", TEMPLATE_URL);
        UpdateSource source = new CommunityUpdateSourcePolicyService().resolve(config);
        assertEquals(UpdateConfig.DEFAULT_CHANNEL, source.channel());
        assertEquals(STABLE_URL, source.manifestUrl());
    }

    @Test
    void configuredPublicBetaRemainsCompatible() {
        UpdateConfig config = new UpdateConfig(true, true, false, "beta",
                "https://updates.example.invalid/beta/update.yml", TEMPLATE_URL);
        UpdateSource source = new CommunityUpdateSourcePolicyService().resolve(config);
        assertEquals("beta", source.channel());
        assertEquals("https://updates.example.invalid/beta/update.yml", source.manifestUrl());
    }

    @Test
    void communityUsesConfiguredSource() {
        UpdateConfig config = new UpdateConfig(
                true,
                true,
                false,
                UpdateConfig.DEFAULT_CHANNEL,
                STABLE_URL,
                TEMPLATE_URL);
        CommunityUpdateSourcePolicyService service =
                new CommunityUpdateSourcePolicyService();

        UpdateSource source = service.resolve(config);

        assertEquals(UpdateConfig.DEFAULT_CHANNEL, source.channel());
        assertEquals(STABLE_URL, source.manifestUrl());
    }
}
