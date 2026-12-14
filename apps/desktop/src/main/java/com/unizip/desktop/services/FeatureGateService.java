/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/FeatureGateService.java
Amac: Community ve paid ozellik erisim sinirini dogrulamak
Modul - Java
Version: 0.3.1
Aciklama: Session-bound authority ve local session revision guard
Bagimli Oldugu Katman: Service | Repo/Model
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.AppFeature;
import com.unizip.desktop.models.LicenseEdition;
import com.unizip.desktop.repositories.LicenseRepository;
import java.io.IOException;
import javax.swing.SwingUtilities;
import java.util.Objects;

public final class FeatureGateService {
    private final LicenseService licenseService;
    private final PaidFeatureAuthorizationService paidAuthority;

    // Keep the public constructor signature used by existing integrations.
    // Legacy local edition is display state, not a paid-feature authority.
    public FeatureGateService(LicenseService licenseService) {
        this(licenseService, PaidFeatureAuthorizationService.denyAll());
    }

    public FeatureGateService(LicenseService licenseService,
                              PaidFeatureAuthorizationService paidAuthority) {
        this.licenseService = Objects.requireNonNull(licenseService, "licenseService");
        this.paidAuthority = Objects.requireNonNull(paidAuthority, "paidAuthority");
    }

    public boolean isAllowed(AppFeature feature) {
        if (feature == null) return false;
        if (feature.minimumEdition() == LicenseEdition.COMMUNITY) return true;

        return authorizePaidSession(feature) != null;
    }

    // Package-local opaque proof for the duration of a single paid operation.
    // No reusable positive decision is stored.
    LicenseRepository.Snapshot authorizePaidSession(AppFeature feature) {
        if (feature == null || feature.minimumEdition() != LicenseEdition.PRO
                || SwingUtilities.isEventDispatchThread()) return null;
        try {
            LicenseRepository.Snapshot session = licenseService.capturePaidSession();
            if (!paidAuthority.isAuthorized(feature, new PaidSessionContext(session.state()))) return null;
            return licenseService.isPaidSessionCurrent(session) ? session : null;
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    boolean isSessionCurrent(LicenseRepository.Snapshot session) {
        if (session == null) return false;
        try {
            return licenseService.isPaidSessionCurrent(session);
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    public void require(AppFeature feature) {
        if (!isAllowed(feature)) {
            throw new IllegalStateException("Bu özellik UniZip Pro lisansı gerektirir");
        }
    }
}
