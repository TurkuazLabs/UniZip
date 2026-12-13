/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/DesktopRuntimeServices.java
Amac: Edition bagimsiz runtime composition
Modul - Java
Version: 0.3.1
Aciklama: Geriye uyumlu update policy ve istege bagli paid feature authority
Bagimli Oldugu Katman: Service
*/
package com.unizip.desktop.services;

import java.util.Objects;

public record DesktopRuntimeServices(
        UpdateSourcePolicyService updateSourcePolicyService,
        PaidFeatureAuthorizationService paidFeatureAuthorizationService
) {
    public DesktopRuntimeServices {
        updateSourcePolicyService = Objects.requireNonNull(
                updateSourcePolicyService,
                "updateSourcePolicyService");
        paidFeatureAuthorizationService = Objects.requireNonNull(
                paidFeatureAuthorizationService, "paidFeatureAuthorizationService");
    }

    // Preserve the existing public constructor and binary signature for older distributions.
    public DesktopRuntimeServices(UpdateSourcePolicyService updateSourcePolicyService) {
        this(updateSourcePolicyService, PaidFeatureAuthorizationService.denyAll());
    }

    public static DesktopRuntimeServices community() {
        return new DesktopRuntimeServices(
                new CommunityUpdateSourcePolicyService());
    }
}
