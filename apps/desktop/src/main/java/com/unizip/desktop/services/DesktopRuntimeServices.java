/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/DesktopRuntimeServices.java
Amac: Edition bagimsiz runtime composition
Modul - Java
Version: 0.3.1
Aciklama: Geriye uyumlu runtime, paid authority ve acik Windows identity
Bagimli Oldugu Katman: Service
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.WindowsFileAssociationIdentity;
import java.util.Objects;
import java.util.Optional;

public record DesktopRuntimeServices(
        UpdateSourcePolicyService updateSourcePolicyService,
        PaidFeatureAuthorizationService paidFeatureAuthorizationService,
        Optional<WindowsFileAssociationIdentity> windowsAssociationIdentity
) {
    public DesktopRuntimeServices {
        updateSourcePolicyService = Objects.requireNonNull(
                updateSourcePolicyService,
                "updateSourcePolicyService");
        paidFeatureAuthorizationService = Objects.requireNonNull(
                paidFeatureAuthorizationService, "paidFeatureAuthorizationService");
        windowsAssociationIdentity = Objects.requireNonNull(
                windowsAssociationIdentity, "windowsAssociationIdentity");
    }

    // Older integrations retain executable-derived registration behavior.
    public DesktopRuntimeServices(UpdateSourcePolicyService updateSourcePolicyService,
                                  PaidFeatureAuthorizationService paidFeatureAuthorizationService) {
        this(updateSourcePolicyService, paidFeatureAuthorizationService, Optional.empty());
    }

    // Preserve the existing public constructor and binary signature for older distributions.
    public DesktopRuntimeServices(UpdateSourcePolicyService updateSourcePolicyService) {
        this(updateSourcePolicyService, PaidFeatureAuthorizationService.denyAll());
    }

    public static DesktopRuntimeServices community() {
        return new DesktopRuntimeServices(
                new CommunityUpdateSourcePolicyService(),
                PaidFeatureAuthorizationService.denyAll(),
                Optional.of(WindowsFileAssociationIdentity.community()));
    }
}
